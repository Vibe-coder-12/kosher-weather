package org.kosherweather;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** What the hours come to: parts of a day, when the rain begins or stops, and the next day's highest and lowest. */
final class Advice {
    static final class Part {
        final String name;
        int code = Sky.UNKNOWN;
        double high = Double.NaN, low = Double.NaN, chance = Double.NaN, rain = Double.NaN;

        Part(String name) {
            this.name = name;
        }
    }

    private Advice() { }

    /** A part of a day, from one clock hour until another (24: midnight), or null if no hours are left in it. */
    static Part part(Forecast f, String name, LocalDate day, int from, int until, long now) {
        Part p = new Part(name);
        Map<Integer, Integer> wet = new HashMap<>(), dry = new HashMap<>();
        boolean any = false;
        for (Forecast.Hour h : f.from(now)) {
            if (!f.date(h.time).equals(day)) continue;
            int clock = Instant.ofEpochSecond(h.time).atZone(f.zone).getHour();
            if (clock < from || clock >= until) continue;
            any = true;
            p.high = Forecast.max(p.high, h.temp);
            p.low = Forecast.min(p.low, h.temp);
            p.chance = Forecast.max(p.chance, h.chance);
            if (!Double.isNaN(h.rain)) p.rain = (Double.isNaN(p.rain) ? 0 : p.rain) + h.rain;
            if (h.code != Sky.UNKNOWN) (Sky.wet(h.code) ? wet : dry).merge(h.code, h.hours, Integer::sum);
        }
        if (!any) return null;
        p.code = Forecast.most(wet.isEmpty() ? dry : wet);
        return p;
    }

    /** Morning, afternoon, evening and night of a day. */
    static List<Part> parts(Forecast f, LocalDate day, long now) {
        List<Part> all = new ArrayList<>();
        Part[] four = {part(f, "Night", day, 0, 6, now), part(f, "Morning", day, 6, 12, now),
                part(f, "Afternoon", day, 12, 18, now), part(f, "Evening", day, 18, 24, now)};
        for (Part p : four) if (p != null) all.add(p);
        return all;
    }

    /** "Rain expected about 15:00"; null when there are no hours. */
    static String outlook(Forecast f, Units u, long now) {
        List<Forecast.Hour> hours = f.from(now);
        if (hours.size() < 6) return null;
        long end = now + 24 * 3600;
        boolean wet = hours.get(0).wet();
        for (Forecast.Hour h : hours) {
            if (h.time > end) break;
            if (h.wet() == wet) continue;
            String at = Instant.ofEpochSecond(h.time).atZone(f.zone).getHour() == 0 ? "midnight"
                    : u.clock(h.time, f.zone) + (f.date(h.time).equals(f.date(now)) ? "" : " tomorrow");
            return wet ? falling(hours.get(0)) + " until about " + at : falling(h) + " expected about " + at;
        }
        return wet ? falling(hours.get(0)) + " for the next 24 hours" : "Dry for the next 24 hours";
    }

    private static String falling(Forecast.Hour h) {
        return Sky.snow(h.code) ? "Snow" : Sky.sleet(h.code) ? "Sleet or ice" : Sky.thunder(h.code) ? "Thunder" : "Rain";
    }

    /** In the next so many hours: {warmest, coldest, strongest gust or wind} hours; null in place of one that isn't given. */
    static Forecast.Hour[] extremes(Forecast f, long now, int hours) {
        Forecast.Hour[] x = new Forecast.Hour[3];
        for (Forecast.Hour h : f.from(now)) {
            if (h.time > now + hours * 3600L) break;
            if (!Double.isNaN(h.temp) && (x[0] == null || h.temp > x[0].temp)) x[0] = h;
            if (!Double.isNaN(h.temp) && (x[1] == null || h.temp < x[1].temp)) x[1] = h;
            if (!Double.isNaN(strength(h)) && (x[2] == null || strength(h) > strength(x[2]))) x[2] = h;
        }
        return x;
    }

    static double strength(Forecast.Hour h) {
        return Double.isNaN(h.gust) ? h.wind : h.gust;
    }

    /** {rain in mm, highest chance, snow in cm} in the next so many hours; NaN where not given. */
    static double[] falling(Forecast f, long now, int hours) {
        double rain = Double.NaN, chance = Double.NaN, snow = Double.NaN;
        for (Forecast.Hour h : f.from(now)) {
            if (h.time >= now + hours * 3600L) break;
            // A step of several hours counts only for its share
            double share = Math.min(1, (now + hours * 3600L - h.time) / 3600.0 / h.hours);
            if (!Double.isNaN(h.rain)) rain = (Double.isNaN(rain) ? 0 : rain) + h.rain * share;
            if (!Double.isNaN(h.snow)) snow = (Double.isNaN(snow) ? 0 : snow) + h.snow * share;
            chance = Forecast.max(chance, h.chance);
        }
        return new double[]{rain, chance, snow};
    }

    /** "rising", "falling" or "steady" over the next three hours; empty if not known. */
    static String pressure(Forecast f, long now) {
        List<Forecast.Hour> left = f.from(now);
        if (left.isEmpty() || Double.isNaN(left.get(0).pressure)) return "";
        for (Forecast.Hour h : left) {
            if (h.time < left.get(0).time + 3 * 3600 || Double.isNaN(h.pressure)) continue;
            double by = h.pressure - left.get(0).pressure;
            return by >= 1 ? "rising" : by <= -1 ? "falling" : "steady";
        }
        return "";
    }

    /** The Beaufort scale's name for a wind in km/h. */
    static String wind(double kmh) {
        if (Double.isNaN(kmh)) return "";
        double[] from = {1, 6, 12, 20, 29, 39, 50, 62, 75, 89, 103, 118};
        String[] names = {"Calm", "Light air", "Light breeze", "Gentle breeze", "Moderate breeze", "Fresh breeze", "Strong breeze",
                "Near gale", "Gale", "Strong gale", "Storm", "Violent storm", "Hurricane force"};
        int i = 0;
        while (i < from.length && Math.round(kmh) >= from[i]) i++;
        return names[i];
    }

    /** From the temperature and humidity (Magnus formula), for a source that doesn't give it. */
    static double dew(double t, double humidity) {
        if (!(humidity > 0)) return Double.NaN;
        double g = Math.log(humidity / 100) + 17.62 * t / (243.12 + t);
        return 243.12 * g / (17.62 - g);
    }

    /** The moon's shape, from the time since a known new moon (right to within about half a day). */
    static String moon(long time) {
        double month = 29.530588853, age = ((time - 947182440L) / 86400.0) % month;
        String[] names = {"New moon", "Waxing crescent", "First quarter", "Waxing, over half", "Full moon", "Waning, over half", "Last quarter", "Waning crescent"};
        // The four exact shapes get about two days each, the ones between them the rest
        double part = age / month * 4, near = Math.rint(part);
        if (Math.abs(part - near) * month / 4 <= 1) return names[(int) near % 4 * 2];
        return names[(int) part * 2 + 1];
    }
}
