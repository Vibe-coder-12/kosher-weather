package org.kosherweather;

import java.util.Locale;

/**
 * Kinds of weather. The numbers are the WMO's (as Open-Meteo gives them), with two added for sleet.
 */
final class Sky {
    static final int UNKNOWN = -1, CLEAR = 0, FAIR = 1, PARTLY = 2, CLOUDY = 3, FOG = 45,
            DRIZZLE = 53, ICE_RAIN = 66, LIGHT_RAIN = 61, RAIN = 63, HEAVY_RAIN = 65, SLEET = 68, LIGHT_SNOW = 71, SNOW = 73, HEAVY_SNOW = 75,
            LIGHT_SHOWERS = 80, SHOWERS = 81, HEAVY_SHOWERS = 82, SLEET_SHOWERS = 83, SNOW_SHOWERS = 85, THUNDER = 95, HAIL = 96;

    private Sky() { }

    static boolean wet(int code) {
        return code >= 51;
    }

    static boolean snow(int code) {
        return code >= 71 && code <= 77 || code == 85 || code == 86;
    }

    static boolean sleet(int code) {
        return code == 56 || code == 57 || code >= 66 && code <= 69 || code == SLEET_SHOWERS;
    }

    static boolean showers(int code) {
        return code >= 80 && code <= 86;
    }

    static boolean thunder(int code) {
        return code >= 95;
    }

    static String name(int code, boolean night) {
        switch (code) {
            case CLEAR: return night ? "Clear" : "Sunny";
            case FAIR: return night ? "Mostly clear" : "Mostly sunny";
            case PARTLY: return "Partly cloudy";
            case CLOUDY: return "Cloudy";
            case 45: case 48: return "Fog";
            case 51: return "Light drizzle";
            case 53: return "Drizzle";
            case 55: return "Heavy drizzle";
            case 56: case 57: return "Freezing drizzle";
            case LIGHT_RAIN: return "Light rain";
            case RAIN: return "Rain";
            case HEAVY_RAIN: return "Heavy rain";
            case 66: case 67: return "Freezing rain";
            case SLEET: case 69: return "Sleet";
            case LIGHT_SNOW: return "Light snow";
            case SNOW: return "Snow";
            case HEAVY_SNOW: return "Heavy snow";
            case 77: return "Snow grains";
            case LIGHT_SHOWERS: return "Light showers";
            case SHOWERS: return "Showers";
            case HEAVY_SHOWERS: return "Heavy showers";
            case SLEET_SHOWERS: return "Sleet showers";
            case 85: return "Snow showers";
            case 86: return "Heavy snow showers";
            case THUNDER: return "Thunderstorms";
            case 96: case 99: return "Thunder and hail";
            default: return "";
        }
    }

    /** From a source's own words, such as "Light Rain Showers" or "Mostly Cloudy". */
    static int fromWords(String words) {
        String w = words.toLowerCase(Locale.ROOT);
        // "Partly Cloudy then Chance Rain": the first part is what that hour begins with
        boolean light = w.contains("light") || w.contains("slight") || w.contains("patchy"), heavy = w.contains("heavy") || w.contains("torrential");
        boolean showers = w.contains("shower");
        if (w.contains("thunder") || w.contains("tropical storm") || w.contains("hurricane") || w.contains("t-storm")) return THUNDER;
        if (w.contains("sleet") || w.contains("wintry") || w.contains("snow") && w.contains("rain")) return showers ? SLEET_SHOWERS : SLEET;
        if (w.contains("freezing") && (w.contains("rain") || w.contains("drizzle"))) return ICE_RAIN;
        if (w.contains("blizzard")) return HEAVY_SNOW;
        if (w.contains("snow") || w.contains("flurries")) return showers ? SNOW_SHOWERS : heavy ? HEAVY_SNOW : light || w.contains("flurries") ? LIGHT_SNOW : SNOW;
        if (w.contains("hail")) return showers ? HEAVY_SHOWERS : HAIL;
        if (showers) return heavy ? HEAVY_SHOWERS : light ? LIGHT_SHOWERS : SHOWERS;
        if (w.contains("drizzle")) return DRIZZLE;
        if (w.contains("rain")) return heavy ? HEAVY_RAIN : light ? LIGHT_RAIN : RAIN;
        if (w.contains("fog") || w.contains("mist") || w.contains("haz") || w.contains("smoke") || w.contains("dust") || w.contains("sand")) return FOG;
        if (w.contains("partly") || w.contains("intervals") || w.contains("mostly cloudy")) return w.contains("mostly") ? CLOUDY : PARTLY;
        if (w.contains("mostly") || w.contains("fair")) return FAIR;
        if (w.contains("sun") || w.contains("clear")) return CLEAR;
        if (w.contains("cloud") || w.contains("overcast") || w.contains("grey")) return CLOUDY;
        return UNKNOWN;
    }

    /** From the Norwegian service's names, such as "lightrainshowersandthunder_day". */
    static int fromYr(String s) {
        if (s.contains("thunder")) return THUNDER;
        boolean showers = s.contains("showers"), light = s.startsWith("light"), heavy = s.startsWith("heavy");
        if (s.contains("sleet")) return showers ? SLEET_SHOWERS : SLEET;
        if (s.contains("snow")) return showers ? SNOW_SHOWERS : heavy ? HEAVY_SNOW : light ? LIGHT_SNOW : SNOW;
        if (s.contains("rain")) return showers ? (heavy ? HEAVY_SHOWERS : light ? LIGHT_SHOWERS : SHOWERS) : heavy ? HEAVY_RAIN : light ? LIGHT_RAIN : RAIN;
        if (s.startsWith("fog")) return FOG;
        if (s.startsWith("clearsky")) return CLEAR;
        if (s.startsWith("fair")) return FAIR;
        if (s.startsWith("partlycloudy")) return PARTLY;
        return s.startsWith("cloudy") ? CLOUDY : UNKNOWN;
    }
}
