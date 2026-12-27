package org.kosherweather;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Xml;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.xmlpull.v1.XmlPullParser;

import java.io.IOException;
import java.io.StringReader;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The weather services that can be chosen, and reading what they send. */
final class Sources {
    static final class Source {
        final String id;
        final String name;
        final String about;
        /** Open-Meteo's name for the forecast (empty: it chooses); null for a service that is asked directly. */
        final String model;

        Source(String id, String name, String about, String model) {
            this.id = id;
            this.name = name;
            this.about = about;
            this.model = model;
        }

        boolean covers(Place p) {
            return !id.equals("nws") || Arrays.asList("US", "PR", "VI", "GU", "AS", "MP").contains(p.country);
        }
    }

    static final List<Source> ALL = Collections.unmodifiableList(Arrays.asList(
            new Source("best", "Best match", "Picks the best forecast for each place", ""),
            new Source("bbc", "BBC Weather", "3 days, without the hours", null),
            new Source("ukmo", "Met Office", "The UK's weather service, 7 days", "ukmo_seamless"),
            new Source("yr", "Yr (Norway)", "Norwegian weather service, 9 days", null),
            new Source("ecmwf", "ECMWF", "The European weather centre, 10 days", "ecmwf_ifs"),
            new Source("nws", "US Weather Service", "US places only, 7 days, with warnings", null),
            new Source("gfs", "NOAA GFS", "The American world forecast, 10 days", "ncep_gfs_seamless"),
            new Source("icon", "DWD", "The German weather service, 7 days", "dwd_icon_seamless"),
            new Source("gem", "Canada", "The Canadian weather service, 10 days", "cmc_gem_seamless")));

    private Sources() { }

    /**
     * What Best match is made of in this place: always a mix, with the main one named. Open-Meteo's answers don't say, but its documentation
     * lists which one comes first in each part of the world (looked up 2026-12-27).
     */
    static String bestIs(Place p) {
        switch (p.country) {
            case "GB": case "IE": case "IM": return "Met Office + others";
            case "US": case "CA": return "NOAA + others";
            case "FR": case "MC": return "M\u00e9t\u00e9o-France + others";
            case "BE": case "NL": return "KNMI, DWD + others";
            case "NO": case "SE": return "MET Norway + others";
            case "DK": case "IS": return "Danish DMI + others";
            case "JP": return "Japan's JMA + others";
            case "DE": case "AT": case "CH": case "LI": case "LU": case "CZ": case "PL": case "SK": case "HU": case "IT": case "SI": case "HR":
            case "BA": case "RS": case "ME": case "AL": case "MK": case "GR": case "BG": case "RO": case "MD": case "UA": case "BY": case "LT":
            case "LV": case "EE": case "FI": case "MT": case "SM": case "VA": return "German DWD + others";
            default: return "a mix of several";      // no one of them first, such as ECMWF, NOAA and DWD
        }
    }

    static Source of(String id) {
        for (Source s : ALL) if (s.id.equals(id)) return s;
        return ALL.get(0);
    }

    /** Downloads a forecast. old: the saved one, or null; it comes back when the source has nothing newer. */
    static Forecast fetch(Context c, Source s, Place p, Forecast old) throws IOException, JSONException {
        long now = System.currentTimeMillis();
        Forecast f;
        try {
            if (s.model != null) {
                String body;
                try {
                    body = Net.get(openMeteoAddress(s, p, true), null).body;
                } catch (Net.Refused e) {
                    if (e.code != 400) throw e;     // it refuses everything if it doesn't know one of the names
                    body = Net.get(openMeteoAddress(s, p, false), null).body;
                }
                f = openMeteo(new JSONObject(body));
            } else if (s.id.equals("yr")) {
                if (old != null && old.expires > now) return old;       // the service asks for this
                Net.Reply r = Net.get(String.format(Locale.US,
                        "https://api.met.no/weatherapi/locationforecast/2.0/complete?lat=%.2f&lon=%.2f", p.lat, p.lon), old == null ? null : old.modified);
                f = r.body == null ? old : yr(new JSONObject(r.body), ZoneId.of(p.zone));
                for (Forecast.Hour h : f.hours) h.night = Sun.night(h.time + h.hours * 1800L, p.lat, p.lon);     // it says so only for clear skies
                f.expires = r.expires;
                if (r.modified != null) f.modified = r.modified;
            } else if (s.id.equals("nws")) {
                JSONObject point = new JSONObject(Net.get(String.format(Locale.US,
                        "https://api.weather.gov/points/%s,%s", p.lat, p.lon), null).body).getJSONObject("properties");
                f = nws(new JSONObject(Net.get(point.getString("forecastHourly") + "?units=si", null).body), ZoneId.of(point.optString("timeZone", p.zone)));
                try {
                    f.warnings.addAll(nwsWarnings(new JSONObject(Net.get(String.format(Locale.US,
                            "https://api.weather.gov/alerts/active?point=%s,%s", p.lat, p.lon), null).body), now));
                } catch (IOException | JSONException e) {
                    f.warnings.add("The warnings could not be checked");
                }
            } else {
                f = bbc(c, p);
            }
        } catch (RuntimeException e) {      // a date or number in a form that was not expected
            throw new JSONException("not understood: " + e.getMessage());
        }
        if (f.hours.isEmpty() && f.days.isEmpty()) throw new JSONException("no forecast in the answer");
        f.fetched = now;
        return f;
    }

    // --- Open-Meteo

    /** more: also what only the details page shows. */
    static String openMeteoAddress(Source s, Place p, boolean more) {
        return String.format(Locale.US, "https://api.open-meteo.com/v1/forecast?latitude=%.2f&longitude=%.2f%s"
                + "&hourly=" + (more ? "dew_point_2m,visibility,snowfall,snow_depth," : "") + "temperature_2m,apparent_temperature,relative_humidity_2m,precipitation_probability,precipitation,"
                + "weather_code,cloud_cover,pressure_msl,wind_speed_10m,wind_direction_10m,wind_gusts_10m,uv_index,is_day"
                + "&daily=" + (more ? "sunshine_duration," : "") + "weather_code,temperature_2m_max,temperature_2m_min,precipitation_sum,precipitation_probability_max,"
                + "wind_speed_10m_max,wind_gusts_10m_max,wind_direction_10m_dominant,uv_index_max"
                + "&timezone=auto&timeformat=unixtime&forecast_days=10", p.lat, p.lon, s.model.isEmpty() ? "" : "&models=" + s.model);
    }

    static Forecast openMeteo(JSONObject o) throws JSONException {
        Forecast f = new Forecast();
        f.zone = ZoneId.of(o.getString("timezone"));
        JSONObject h = o.getJSONObject("hourly");
        JSONArray t = h.getJSONArray("time");
        for (int i = 0; i < t.length(); i++) {
            Forecast.Hour x = new Forecast.Hour();
            x.time = t.getLong(i);
            x.temp = at(h, "temperature_2m", i);
            if (Double.isNaN(x.temp)) continue;     // past the end of this forecast
            x.feels = at(h, "apparent_temperature", i);
            x.humidity = at(h, "relative_humidity_2m", i);
            x.chance = at(h, "precipitation_probability", i);
            x.rain = at(h, "precipitation", i);
            x.pressure = at(h, "pressure_msl", i);
            x.wind = at(h, "wind_speed_10m", i);
            x.from = at(h, "wind_direction_10m", i);
            x.gust = at(h, "wind_gusts_10m", i);
            x.uv = at(h, "uv_index", i);
            x.night = at(h, "is_day", i) == 0;
            x.dew = at(h, "dew_point_2m", i);
            x.cloud = at(h, "cloud_cover", i);
            x.sight = at(h, "visibility", i);
            x.snow = at(h, "snowfall", i);
            x.lying = at(h, "snow_depth", i) * 100;
            x.code = code(at(h, "weather_code", i), x.rain, at(h, "cloud_cover", i));
            f.hours.add(x);
        }
        JSONObject d = o.getJSONObject("daily");
        t = d.getJSONArray("time");
        for (int i = 0; i < t.length(); i++) {
            Forecast.Day x = new Forecast.Day();
            // The start of the day there; its middle is in that day whatever the clocks do
            x.date = Instant.ofEpochSecond(t.getLong(i) + 43200).atZone(f.zone).toLocalDate();
            x.high = at(d, "temperature_2m_max", i);
            x.low = at(d, "temperature_2m_min", i);
            if (Double.isNaN(x.high) || Double.isNaN(x.low)) continue;
            x.chance = at(d, "precipitation_probability_max", i);
            x.rain = at(d, "precipitation_sum", i);
            x.wind = at(d, "wind_speed_10m_max", i);
            x.from = at(d, "wind_direction_10m_dominant", i);
            x.gust = at(d, "wind_gusts_10m_max", i);
            x.uv = at(d, "uv_index_max", i);
            x.shine = at(d, "sunshine_duration", i);
            x.code = code(at(d, "weather_code", i), x.rain, Double.NaN);
            f.days.add(x);
        }
        return f;
    }

    private static double at(JSONObject o, String name, int i) {
        JSONArray a = o.optJSONArray(name);
        return a == null ? Double.NaN : a.optDouble(i);
    }

    private static int code(double given, double rain, double cloud) {
        if (!Double.isNaN(given)) return (int) given;
        if (rain >= 0.1) return rain >= 4 ? Sky.HEAVY_RAIN : rain >= 1 ? Sky.RAIN : Sky.LIGHT_RAIN;
        return Double.isNaN(cloud) ? Sky.UNKNOWN : cloud < 15 ? Sky.CLEAR : cloud < 40 ? Sky.FAIR : cloud < 75 ? Sky.PARTLY : Sky.CLOUDY;
    }

    // --- Yr, the Norwegian Meteorological Institute

    static Forecast yr(JSONObject o, ZoneId zone) throws JSONException {
        Forecast f = new Forecast();
        f.zone = zone;
        JSONArray a = o.getJSONObject("properties").getJSONArray("timeseries");
        for (int i = 0; i < a.length(); i++) {
            JSONObject e = a.getJSONObject(i), data = e.getJSONObject("data");
            JSONObject in = data.getJSONObject("instant").getJSONObject("details");
            JSONObject next = data.optJSONObject("next_1_hours");
            Forecast.Hour x = new Forecast.Hour();
            if (next == null) {
                next = data.optJSONObject("next_6_hours");
                x.hours = 6;
            }
            if (next == null) continue;
            x.time = OffsetDateTime.parse(e.getString("time")).toEpochSecond();
            JSONObject n = next.optJSONObject("details");
            if (n == null) n = new JSONObject();
            x.temp = in.optDouble("air_temperature");
            x.feels = in.optDouble("apparent_air_temperature");
            if (Double.isNaN(x.feels)) x.feels = feels(x.temp, in.optDouble("relative_humidity"), in.optDouble("wind_speed") * 3.6);
            x.humidity = in.optDouble("relative_humidity");
            x.pressure = in.optDouble("air_pressure_at_sea_level");
            x.wind = in.optDouble("wind_speed") * 3.6;
            x.gust = in.optDouble("wind_speed_of_gust") * 3.6;
            x.from = in.optDouble("wind_from_direction");
            x.uv = in.optDouble("ultraviolet_index_clear_sky");
            x.dew = in.optDouble("dew_point_temperature");
            x.cloud = in.optDouble("cloud_area_fraction");
            x.rain = n.optDouble("precipitation_amount");
            x.top = n.optDouble("air_temperature_max");
            x.bottom = n.optDouble("air_temperature_min");
            x.chance = n.optDouble("probability_of_precipitation");
            String symbol = next.getJSONObject("summary").getString("symbol_code");
            x.code = Sky.fromYr(symbol);
            x.night = symbol.endsWith("_night");
            // The hourly part and the six-hourly part must not overlap
            if (!f.hours.isEmpty()) {
                Forecast.Hour last = f.hours.get(f.hours.size() - 1);
                if (last.time + last.hours * 3600L > x.time) last.hours = (int) Math.max(1, (x.time - last.time) / 3600);
            }
            f.hours.add(x);
        }
        f.daysFromHours();
        return f;
    }

    /** What it feels like: the usual wind chill and heat index formulas, for services that don't say. °C and km/h. */
    static double feels(double t, double humidity, double wind) {
        if (t <= 10 && Double.isNaN(wind)) return Double.NaN;
        if (t <= 10 && wind > 4.8) {
            double w = Math.pow(wind, 0.16);
            return 13.12 + 0.6215 * t - 11.37 * w + 0.3965 * t * w;
        }
        if (t >= 27 && humidity >= 40) {
            double r = humidity;
            return -8.784695 + 1.61139411 * t + 2.338549 * r - 0.14611605 * t * r - 0.012308094 * t * t - 0.016424828 * r * r
                    + 0.002211732 * t * t * r + 0.00072546 * t * r * r - 0.000003582 * t * t * r * r;
        }
        return t;
    }

    // --- US National Weather Service

    static Forecast nws(JSONObject o, ZoneId zone) throws JSONException {
        Forecast f = new Forecast();
        f.zone = zone;
        JSONArray a = o.getJSONObject("properties").getJSONArray("periods");
        for (int i = 0; i < a.length(); i++) {
            JSONObject p = a.getJSONObject(i);
            Forecast.Hour x = new Forecast.Hour();
            x.time = OffsetDateTime.parse(p.getString("startTime")).toEpochSecond();
            x.temp = p.optDouble("temperature");
            if ("F".equals(p.optString("temperatureUnit"))) x.temp = (x.temp - 32) / 1.8;
            x.humidity = value(p, "relativeHumidity");
            x.dew = value(p, "dewpoint");
            x.chance = value(p, "probabilityOfPrecipitation");
            x.wind = speed(p.optString("windSpeed"));
            x.from = direction(p.optString("windDirection"));
            x.feels = feels(x.temp, x.humidity, x.wind);
            x.words = p.optString("shortForecast");
            x.code = Sky.fromWords(x.words);
            if (x.words.isEmpty()) x.words = null;
            x.night = !p.optBoolean("isDaytime", true);
            f.hours.add(x);
        }
        f.daysFromHours();
        return f;
    }

    private static double value(JSONObject o, String name) {
        JSONObject v = o.optJSONObject(name);
        return v == null ? Double.NaN : v.optDouble("value");
    }

    /** "10 to 15 mph" or "16 km/h": the highest, in km/h. */
    static double speed(String s) {
        Matcher m = Pattern.compile("[0-9.]+").matcher(s);
        double most = Double.NaN;
        while (m.find()) most = Forecast.max(most, Double.parseDouble(m.group()));
        return s.contains("mph") ? most * 1.609344 : most;
    }

    private static final List<String> POINTS = Arrays.asList("N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE",
            "S", "SSW", "SW", "WSW", "W", "WNW", "NW", "NNW");

    static double direction(String s) {
        int i = POINTS.indexOf(s);
        return i < 0 ? Double.NaN : i * 22.5;
    }

    static String direction(double degrees) {
        return Double.isNaN(degrees) ? "" : POINTS.get((int) Math.round(degrees / 45) % 8 * 2);
    }

    static List<String> nwsWarnings(JSONObject o, long now) throws JSONException {
        List<String> all = new ArrayList<>();
        JSONArray a = o.getJSONArray("features");
        for (int i = 0; i < a.length(); i++) {
            JSONObject p = a.getJSONObject(i).getJSONObject("properties");
            String event = p.optString("event");
            if (!event.isEmpty() && !"Test".equals(p.optString("status")) && !all.contains(event)) all.add(event);
        }
        return all;
    }

    // --- BBC Weather's public RSS feeds: three days, and the last measurement

    private static final String BBC = "https://weather-broker-cdn.api.bbci.co.uk/en/";

    private static Forecast bbc(Context c, Place p) throws IOException, JSONException {
        // The BBC knows only some places: try this one, then the nearest town, then the nearest bigger ones
        List<Long> tried = new ArrayList<>();
        SharedPreferences known = c.getSharedPreferences("bbc", Context.MODE_PRIVATE);
        for (int people : new int[]{-1, 0, 1000, 15_000, 50_000, 100_000, 300_000}) {
            long id = people < 0 ? known.getLong(p.key(), 0) : p.id;     // -1: the one that worked before
            if (people <= 0 && (id == 0 || tried.contains(id))) continue;
            if (people > 0 || id == Place.HERE) {
                long[] skip = new long[tried.size()];
                for (int i = 0; i < skip.length; i++) skip[i] = tried.get(i);
                Place near = Places.nearest(c, p.lat, p.lon, people, skip);
                if (near == null) continue;
                id = near.id;
            }
            tried.add(id);
            String xml = bbcFeed("forecast/rss/3day/" + id);
            Forecast f = xml == null ? null : bbcDays(xml, ZoneId.of(p.zone));
            if (f == null || f.days.isEmpty()) continue;
            known.edit().putLong(p.key(), id).apply();
            if (p.name.equals(f.town)) f.town = null;
            try {
                xml = bbcFeed("observation/rss/" + id);
                f.now = xml == null ? null : bbcNow(xml, p);
            } catch (IOException | JSONException | RuntimeException e) {
                f.now = null;       // the days are still good
            }
            return f;
        }
        throw new Net.Refused(404);
    }

    /** A feed of the BBC's, or null if it doesn't have this place. */
    private static String bbcFeed(String which) throws IOException {
        for (int go = 0; ; go++) {
            try {
                return Net.get(BBC + which, null).body;
            } catch (Net.Refused e) {
                if (e.code == 404 || e.code == 400) return null;
                // "Not in the cache, come back in 2 seconds": usual for a place nobody asked for lately
                if (e.code != 503 || go == 2) throw e;
            }
            try {
                Thread.sleep(2500);
            } catch (InterruptedException e) {
                throw new IOException("stopped");
            }
        }
    }

    /** The items of a feed: {title, description, publication date}. */
    private static List<String[]> items(String xml) throws JSONException {
        List<String[]> all = new ArrayList<>();
        try {
            XmlPullParser x = Xml.newPullParser();
            x.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false);
            x.setInput(new StringReader(xml));
            String[] item = null;
            for (int e = x.getEventType(); e != XmlPullParser.END_DOCUMENT; e = x.next()) {
                if (e == XmlPullParser.START_TAG) {
                    if (x.getName().equals("item")) item = new String[]{"", "", ""};
                    else if (item != null) {
                        int i = Arrays.asList("title", "description", "pubDate").indexOf(x.getName());
                        if (i >= 0) item[i] = x.nextText().trim();
                    }
                } else if (e == XmlPullParser.END_TAG && x.getName().equals("item") && item != null) {
                    all.add(item);
                    item = null;
                }
            }
        } catch (Exception e) {
            throw new JSONException("the feed can't be read");
        }
        return all;
    }

    private static final java.time.format.DateTimeFormatter RSS_DATE = java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME;

    static Forecast bbcDays(String xml, ZoneId zone) throws JSONException {
        Forecast f = new Forecast();
        f.zone = zone;
        Matcher town = Pattern.compile("Forecast for +([^<]*?)(?:, [A-Z]{2})?\\s*<").matcher(xml);
        if (town.find()) f.town = town.group(1).replace("&amp;", "&");
        List<String[]> items = items(xml);
        // The first is "Today" or "Tonight" (after midnight still the night before); the others have the day's name, so count from them
        LocalDate next = null;
        for (int i = 0; i < items.size() && next == null; i++) {
            LocalDate made = items.get(i)[2].isEmpty() ? LocalDate.now(zone) : OffsetDateTime.parse(items.get(i)[2], RSS_DATE).atZoneSameInstant(zone).toLocalDate();
            for (int j = -1; j <= 1; j++) {
                if (items.get(i)[0].toUpperCase(Locale.ROOT).startsWith(made.plusDays(i + j).getDayOfWeek().name() + ":")) next = made.plusDays(j);
            }
        }
        if (next == null) next = LocalDate.now(zone);
        for (String[] item : items) {
            // "Today: Light Rain, Minimum Temperature: 5°C (41°F) Maximum Temperature: 9°C (48°F)", or
            // "Tonight: Clear Sky, Minimum Temperature: 5°C (41°F)", or "Monday: ..."
            Matcher m = Pattern.compile("^([A-Za-z]+): *([^,]*)").matcher(item[0]);
            if (!m.find()) continue;
            Forecast.Day d = new Forecast.Day();
            d.date = next;
            next = next.plusDays(1);
            d.words = m.group(2).trim();
            d.code = Sky.fromWords(d.words);
            if (d.words.isEmpty() || d.words.equalsIgnoreCase("not available")) d.words = null;
            String all = item[0] + ", " + item[1];
            d.high = after(all, "Maximum Temperature");
            d.low = after(all, "Minimum Temperature");
            d.wind = after(all, "Wind Speed") * 1.609344;
            d.from = compass(all);
            d.uv = after(all, "UV Risk");
            f.days.add(d);
        }
        return f;
    }

    static Forecast.Hour bbcNow(String xml, Place p) throws JSONException {
        List<String[]> items = items(xml);
        if (items.isEmpty()) return null;
        String[] item = items.get(0);
        // "Sunday - 18:00 GMT: Light Cloud, 9°C (48°F)"
        Forecast.Hour h = new Forecast.Hour();
        h.time = OffsetDateTime.parse(item[2], RSS_DATE).toEpochSecond();
        h.temp = after(item[1], "Temperature");
        if (Double.isNaN(h.temp)) return null;
        String words = item[0].split(",")[0];
        words = words.substring(words.lastIndexOf(':') + 1).trim();
        if (!words.isEmpty() && !words.equalsIgnoreCase("not available")) {
            h.words = words;
            h.code = Sky.fromWords(h.words);
        }
        h.wind = after(item[1], "Wind Speed") * 1.609344;
        h.from = compass(item[1]);
        h.humidity = after(item[1], "Humidity");
        h.pressure = after(item[1], "Pressure");
        Matcher seen = Pattern.compile("Visibility: *([A-Za-z ]+)").matcher(item[1]);
        if (seen.find()) h.seen = seen.group(1).trim();
        h.feels = feels(h.temp, h.humidity, h.wind);
        h.night = Sun.night(h.time, p.lat, p.lon);
        return h;
    }

    private static double after(String s, String name) {
        Matcher m = Pattern.compile("(?:^|[^A-Za-z] ?)" + name + ": *(-?[0-9.]+)").matcher(s);
        return m.find() ? Double.parseDouble(m.group(1)) : Double.NaN;
    }

    /** "Wind Direction: South South Westerly". */
    private static double compass(String s) {
        Matcher m = Pattern.compile("Wind Direction: *([A-Za-z ]+)").matcher(s);
        if (!m.find()) return Double.NaN;
        StringBuilder b = new StringBuilder();
        for (String w : m.group(1).trim().split(" +")) {
            for (String point : new String[]{"North", "South", "East", "West"}) if (w.toLowerCase(Locale.ROOT).startsWith(point.toLowerCase(Locale.ROOT))) b.append(point.charAt(0));
        }
        return direction(b.toString());
    }
}
