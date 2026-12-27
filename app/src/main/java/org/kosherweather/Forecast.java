package org.kosherweather;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * One source's forecast for one place. °C, km/h, mm and hPa; NaN is "this source doesn't say".
 * Times are seconds since 1970.
 */
final class Forecast {
    /** The weather at a moment, or in an hour (or several: hours). */
    static final class Hour {
        long time;
        int hours = 1;
        int code = Sky.UNKNOWN;
        /** The source's own words; null: Sky's. */
        String words;
        boolean night;
        double temp = Double.NaN, feels = Double.NaN, humidity = Double.NaN, wind = Double.NaN, gust = Double.NaN,
                from = Double.NaN, chance = Double.NaN, rain = Double.NaN, uv = Double.NaN, pressure = Double.NaN,
                /* cloud in %, sight in metres, snow in cm, lying snow in cm */
                dew = Double.NaN, cloud = Double.NaN, sight = Double.NaN, snow = Double.NaN, lying = Double.NaN;
        /** How far one can see, for a source that says it in words ("Good"). */
        String seen;

        String sky() {
            return words != null ? words : Sky.name(code, night);
        }

        /** The highest and lowest in a step of several hours; only for making the days, not saved. */
        double top = Double.NaN, bottom = Double.NaN;

        boolean wet() {
            return Sky.wet(code) || rain >= 0.2 * hours;
        }

        private JSONObject json() throws JSONException {
            JSONObject o = new JSONObject().put("t", time).put("n", hours).put("c", code).put("d", night ? 1 : 0);
            if (words != null) o.put("w", words);
            put(o, "te", temp); put(o, "fe", feels); put(o, "hu", humidity); put(o, "wi", wind); put(o, "gu", gust);
            put(o, "fr", from); put(o, "ch", chance); put(o, "ra", rain); put(o, "uv", uv); put(o, "pr", pressure);
            put(o, "de", dew); put(o, "cl", cloud); put(o, "si", sight); put(o, "sn", snow); put(o, "ly", lying);
            if (seen != null) o.put("se", seen);
            return o;
        }

        private static Hour from(JSONObject o) throws JSONException {
            Hour h = new Hour();
            h.time = o.getLong("t"); h.hours = o.getInt("n"); h.code = o.getInt("c"); h.night = o.getInt("d") == 1;
            h.words = o.has("w") ? o.getString("w") : null;
            h.temp = o.optDouble("te"); h.feels = o.optDouble("fe"); h.humidity = o.optDouble("hu"); h.wind = o.optDouble("wi");
            h.gust = o.optDouble("gu"); h.from = o.optDouble("fr"); h.chance = o.optDouble("ch"); h.rain = o.optDouble("ra");
            h.uv = o.optDouble("uv"); h.pressure = o.optDouble("pr");
            h.dew = o.optDouble("de"); h.cloud = o.optDouble("cl"); h.sight = o.optDouble("si"); h.snow = o.optDouble("sn"); h.lying = o.optDouble("ly");
            h.seen = o.has("se") ? o.getString("se") : null;
            return h;
        }
    }

    static final class Day {
        LocalDate date;
        int code = Sky.UNKNOWN;
        String words;
        double high = Double.NaN, low = Double.NaN, chance = Double.NaN, rain = Double.NaN, wind = Double.NaN, gust = Double.NaN,
                from = Double.NaN, uv = Double.NaN, shine = Double.NaN;      // shine: seconds of sunshine

        String sky() {
            return words != null ? words : Sky.name(code, false);
        }

        private JSONObject json() throws JSONException {
            JSONObject o = new JSONObject().put("d", date.toEpochDay()).put("c", code);
            if (words != null) o.put("w", words);
            put(o, "hi", high); put(o, "lo", low); put(o, "ch", chance); put(o, "ra", rain); put(o, "wi", wind);
            put(o, "gu", gust); put(o, "fr", from); put(o, "uv", uv); put(o, "sh", shine);
            return o;
        }

        private static Day from(JSONObject o) throws JSONException {
            Day d = new Day();
            d.date = LocalDate.ofEpochDay(o.getLong("d")); d.code = o.getInt("c"); d.words = o.has("w") ? o.getString("w") : null;
            d.high = o.optDouble("hi"); d.low = o.optDouble("lo"); d.chance = o.optDouble("ch"); d.rain = o.optDouble("ra");
            d.wind = o.optDouble("wi"); d.gust = o.optDouble("gu"); d.from = o.optDouble("fr"); d.uv = o.optDouble("uv"); d.shine = o.optDouble("sh");
            return d;
        }
    }

    /** When it was downloaded, and until when the source asks not to be asked again (both in milliseconds). */
    long fetched;
    long expires;
    String modified;
    ZoneId zone = ZoneId.of("UTC");
    /** What is measured or expected now; null: use the hour. */
    Hour now;
    final List<Hour> hours = new ArrayList<>();
    final List<Day> days = new ArrayList<>();
    /** Official warnings (US National Weather Service only). */
    final List<String> warnings = new ArrayList<>();
    /** The town the source gives it for, when that isn't the place itself. */
    String town;

    private static void put(JSONObject o, String k, double v) throws JSONException {
        if (!Double.isNaN(v) && !Double.isInfinite(v)) o.put(k, Math.round(v * 100) / 100.0);
    }

    LocalDate date(long time) {
        return Instant.ofEpochSecond(time).atZone(zone).toLocalDate();
    }

    /** The hours from the one we are in. */
    List<Hour> from(long time) {
        List<Hour> left = new ArrayList<>();
        for (Hour h : hours) if (h.time + h.hours * 3600L > time) left.add(h);
        return left;
    }

    /** The days from today. */
    List<Day> daysFrom(long time) {
        LocalDate today = date(time);
        List<Day> left = new ArrayList<>();
        for (Day d : days) if (!d.date.isBefore(today)) left.add(d);
        return left;
    }

    /** The weather now, or null. A measurement over three hours old gives way to the hour's forecast. */
    Hour current(long time) {
        List<Hour> left = from(time);
        Hour hour = left.isEmpty() || left.get(0).time > time + 3600 ? null : left.get(0);
        if (now != null && (time - now.time < 3 * 3600 && (hour == null || now.time >= hour.time - 3600))) return now;
        return hour;
    }

    /** Makes the days out of the hours, for sources that give only hours. */
    void daysFromHours() {
        Map<LocalDate, List<Hour>> by = new java.util.LinkedHashMap<>();
        for (Hour h : hours) by.computeIfAbsent(date(h.time), k -> new ArrayList<>()).add(h);
        for (Map.Entry<LocalDate, List<Hour>> e : by.entrySet()) {
            Day d = new Day();
            d.date = e.getKey();
            int covered = 0, wetHours = 0;
            Map<Integer, Integer> wet = new HashMap<>(), dry = new HashMap<>();
            for (Hour h : e.getValue()) {
                covered += h.hours;
                d.high = max(d.high, max(h.temp, h.top));
                d.low = min(d.low, min(h.temp, h.bottom));
                d.chance = max(d.chance, h.chance);
                if (h.wind > d.wind || Double.isNaN(d.wind)) {
                    d.wind = h.wind;
                    d.from = h.from;
                }
                d.gust = max(d.gust, h.gust);
                d.uv = max(d.uv, h.uv);
                if (!Double.isNaN(h.rain)) d.rain = (Double.isNaN(d.rain) ? 0 : d.rain) + h.rain;
                int clock = Instant.ofEpochSecond(h.time).atZone(zone).getHour();
                if (h.code == Sky.UNKNOWN || (clock < 6 || clock > 21) && e.getValue().size() > 8) continue;    // the day, not the night
                if (Sky.wet(h.code)) wetHours += h.hours;
                (Sky.wet(h.code) ? wet : dry).merge(h.code, h.hours, Integer::sum);
            }
            // The last day is usually only its first hours: leave it out
            if (!days.isEmpty() && covered < 15) continue;
            d.code = most(wetHours >= 2 || dry.isEmpty() ? wet : dry);
            days.add(d);
        }
    }

    static int most(Map<Integer, Integer> count) {
        int best = Sky.UNKNOWN, n = 0;
        for (Map.Entry<Integer, Integer> e : count.entrySet()) {
            if (e.getValue() > n || e.getValue() == n && e.getKey() > best) {
                best = e.getKey();
                n = e.getValue();
            }
        }
        return best;
    }

    static double max(double a, double b) {
        return Double.isNaN(a) ? b : Double.isNaN(b) ? a : Math.max(a, b);
    }

    static double min(double a, double b) {
        return Double.isNaN(a) ? b : Double.isNaN(b) ? a : Math.min(a, b);
    }

    JSONObject json() throws JSONException {
        JSONObject o = new JSONObject().put("fetched", fetched).put("expires", expires).put("zone", zone.getId());
        if (modified != null) o.put("modified", modified);
        if (town != null) o.put("town", town);
        if (now != null) o.put("now", now.json());
        JSONArray h = new JSONArray(), d = new JSONArray(), w = new JSONArray();
        for (Hour x : hours) h.put(x.json());
        for (Day x : days) d.put(x.json());
        for (String x : warnings) w.put(x);
        return o.put("hours", h).put("days", d).put("warnings", w);
    }

    static Forecast from(JSONObject o) throws JSONException {
        Forecast f = new Forecast();
        f.fetched = o.getLong("fetched");
        f.expires = o.optLong("expires");
        f.zone = ZoneId.of(o.getString("zone"));
        f.modified = o.has("modified") ? o.getString("modified") : null;
        f.town = o.has("town") ? o.getString("town") : null;
        if (o.has("now")) f.now = Hour.from(o.getJSONObject("now"));
        JSONArray h = o.getJSONArray("hours"), d = o.getJSONArray("days"), w = o.getJSONArray("warnings");
        for (int i = 0; i < h.length(); i++) f.hours.add(Hour.from(h.getJSONObject(i)));
        for (int i = 0; i < d.length(); i++) f.days.add(Day.from(d.getJSONObject(i)));
        for (int i = 0; i < w.length(); i++) f.warnings.add(w.getString(i));
        return f;
    }
}
