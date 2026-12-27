package org.kosherweather;

import java.time.LocalDate;
import java.time.ZoneOffset;

/** Sunrise and sunset, worked out on the phone (sea level, within about a minute or two). */
final class Sun {
    private Sun() { }

    /** {sunrise, sunset} in seconds since 1970, or null where the sun doesn't rise or set that day. */
    static long[] times(LocalDate date, double lat, double lon) {
        double noonGuess = date.atStartOfDay(ZoneOffset.UTC).toEpochSecond() + 43200 - lon * 240;
        double[] out = new double[2];
        for (int i = 0; i < 2; i++) {
            double t = noonGuess;
            for (int pass = 0; pass < 3; pass++) {      // the sun moves a little between noon and then
                double[] s = sun(t);
                double noon = noonGuess - s[1] * 60;
                double r = Math.toRadians(lat), d = s[0];
                double cos = (Math.sin(Math.toRadians(-0.833)) - Math.sin(r) * Math.sin(d)) / (Math.cos(r) * Math.cos(d));
                if (cos < -1 || cos > 1) return null;
                double half = Math.toDegrees(Math.acos(cos)) * 240;
                t = i == 0 ? noon - half : noon + half;
            }
            out[i] = t;
        }
        return new long[]{Math.round(out[0]), Math.round(out[1])};
    }

    static boolean night(long time, double lat, double lon) {
        double[] s = sun(time);
        double noon = Math.floorMod(time, 86400L) + lon * 240 + s[1] * 60 - 43200;
        double angle = Math.toRadians(noon / 240), r = Math.toRadians(lat);
        return Math.sin(r) * Math.sin(s[0]) + Math.cos(r) * Math.cos(s[0]) * Math.cos(angle) < Math.sin(Math.toRadians(-0.833));
    }

    /** {how far north the sun is, in radians; how far ahead of the clock it is, in minutes} (NOAA's formulas). */
    private static double[] sun(double time) {
        double c = (time / 86400 + 2440587.5 - 2451545) / 36525;
        double l = Math.toRadians((280.46646 + c * (36000.76983 + c * 0.0003032)) % 360);
        double m = Math.toRadians(357.52911 + c * (35999.05029 - 0.0001537 * c));
        double e = 0.016708634 - c * 0.000042037;
        double centre = Math.sin(m) * (1.914602 - c * 0.004817) + Math.sin(2 * m) * 0.019993 + Math.sin(3 * m) * 0.000289;
        double om = Math.toRadians(125.04 - 1934.136 * c);
        double lon = Math.toRadians(Math.toDegrees(l) + centre - 0.00569 - 0.00478 * Math.sin(om));
        double tilt = Math.toRadians(23.4392911 - 0.0130042 * c + 0.00256 * Math.cos(om));
        double y = Math.pow(Math.tan(tilt / 2), 2);
        double ahead = 4 * Math.toDegrees(y * Math.sin(2 * l) - 2 * e * Math.sin(m) + 4 * e * y * Math.sin(m) * Math.cos(2 * l)
                - 0.5 * y * y * Math.sin(4 * l) - 1.25 * e * e * Math.sin(2 * m));
        return new double[]{Math.asin(Math.sin(tilt) * Math.sin(lon)), ahead};
    }
}
