package org.kosherweather;

import android.content.Context;
import android.content.SharedPreferences;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** Writes numbers the way the reader chose. NaN ("not given") becomes nothing. */
final class Units {
    private final Context context;
    private final SharedPreferences prefs;

    Units(Context c) {
        context = c;
        prefs = c.getSharedPreferences("weather", Context.MODE_PRIVATE);
    }

    private static boolean american() {
        return Locale.getDefault().getCountry().equals("US");
    }

    boolean fahrenheit() {
        return prefs.getBoolean("fahrenheit", american());
    }

    boolean mph() {
        return prefs.getBoolean("mph", american() || Locale.getDefault().getCountry().equals("GB"));
    }

    boolean inches() {
        return prefs.getBoolean("inches", american());
    }

    boolean twelve() {
        return prefs.getBoolean("twelve", !android.text.format.DateFormat.is24HourFormat(context));
    }

    String temp(double c) {
        return Double.isNaN(c) ? "" : Math.round(fahrenheit() ? c * 1.8 + 32 : c) + "\u00b0";
    }

    String range(double high, double low) {
        return Double.isNaN(high) ? "low " + temp(low) : Double.isNaN(low) ? temp(high) : temp(high) + " / " + temp(low);
    }

    static String percent(double v) {
        return Double.isNaN(v) ? "" : Math.round(v) + "%";
    }

    String wind(double kmh, double from) {
        if (Double.isNaN(kmh)) return "";
        String s = mph() ? Math.round(kmh / 1.609344) + " mph" : Math.round(kmh) + " km/h";
        String d = Sources.direction(from);
        return d.isEmpty() ? s : s + " " + d;
    }

    String rain(double mm) {
        if (Double.isNaN(mm)) return "";
        if (inches()) return mm < 0.13 ? mm < 0.03 ? "0 in" : "trace" : String.format(Locale.US, "%.2f in", mm / 25.4);
        return mm < 0.05 ? "0 mm" : String.format(Locale.US, mm < 10 ? "%.1f mm" : "%.0f mm", mm);
    }

    /** Metres in; the services stop counting somewhere above 20 km. */
    String far(double m) {
        if (Double.isNaN(m)) return "";
        double v = mph() ? m / 1609.344 : m / 1000;
        String unit = mph() ? " miles" : " km";
        return v < 1 ? mph() ? Math.round(m / 0.9144 / 10) * 10 + " yards" : Math.round(m / 10) * 10 + " m" : (v < 10 ? String.format(Locale.US, "%.1f", v) : Math.round(v)) + unit;
    }

    /** Snow, in centimetres. */
    String snow(double cm) {
        return Double.isNaN(cm) ? "" : inches() ? String.format(Locale.US, "%.1f in", cm / 2.54) : String.format(Locale.US, "%.1f cm", cm);
    }

    static String length(long seconds) {
        long m = Math.round(seconds / 60.0);
        return m / 60 + " h " + m % 60 + " min";
    }

    String clock(long time, ZoneId zone) {
        return Instant.ofEpochSecond(time).atZone(zone).format(DateTimeFormatter.ofPattern(twelve() ? "h:mm a" : "HH:mm", Locale.ENGLISH))
                .replace("AM", "am").replace("PM", "pm");
    }

    /** Short, for the graph: "15" or "3pm". */
    String hour(long time, ZoneId zone) {
        return Instant.ofEpochSecond(time).atZone(zone).format(DateTimeFormatter.ofPattern(twelve() ? "ha" : "HH", Locale.ENGLISH)).toLowerCase(Locale.ROOT);
    }
}
