package org.kosherweather;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.zip.GZIPInputStream;

/**
 * Finding places. The app has its own list of 170,000 towns (assets/places.z, from GeoNames, made by
 * tools/make_places.py), so the search works offline; smaller places are looked up at Open-Meteo.
 * The list is kept as plain bytes, one line for each place, biggest first: making 170,000 objects
 * would be slow on a small phone.
 */
final class Places {
    private static byte[] data;

    private Places() { }

    private static synchronized byte[] data(Context c) throws IOException {
        if (data == null) {
            try (InputStream in = new GZIPInputStream(c.getAssets().open("places.z"), 1 << 16)) {
                ByteArrayOutputStream out = new ByteArrayOutputStream(12_000_000);
                byte[] b = new byte[1 << 16];
                for (int n; (n = in.read(b)) > 0; ) out.write(b, 0, n);
                data = out.toByteArray();
            }
        }
        return data;
    }

    /** As in make_places.py: small letters, no accents or apostrophes, hyphens as spaces. */
    static String fold(String s) {
        return Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}+", "").toLowerCase(Locale.ROOT)
                .replaceAll("[\u2018\u2019\u02bb\u02bc'`\"\u05f3\u05f4.]", "")
                .replaceAll("[-\u2013\u05be,/|\\s]+", " ").trim();
    }

    /** Places whose name (or another name of theirs) is or begins with what was typed, the biggest first. */
    static List<Place> search(Context c, String typed, int most) throws IOException {
        String q = fold(typed);
        List<Place> found = new ArrayList<>();
        if (q.isEmpty()) return found;
        byte[] d = data(c);
        collect(d, "|" + q + "|", null, most, found);
        if (found.size() < most) collect(d, "|" + q, null, most, found);
        // "lakewood nj", "manchester england"
        int cut = q.lastIndexOf(' ');
        if (cut > 0 && found.size() < most) collect(d, "|" + q.substring(0, cut) + "|", q.substring(cut + 1), most, found);
        return found;
    }

    private static void collect(byte[] d, String what, String where, int most, List<Place> found) {
        byte[] w = what.getBytes(StandardCharsets.UTF_8);
        int at = 0;
        while (found.size() < most && (at = indexOf(d, w, at)) >= 0) {
            int from = at;
            while (from > 0 && d[from - 1] != '\n') from--;
            int to = at;
            while (to < d.length && d[to] != '\n') to++;
            Place p = parse(new String(d, from, to - from, StandardCharsets.UTF_8));
            at = to;
            boolean take = where == null || fold(p.region).startsWith(where) || fold(p.countryName()).startsWith(where)
                    || p.country.equalsIgnoreCase(where) || where.equals("uk") && p.country.equals("GB")
                    || where.equals("usa") && p.country.equals("US");
            for (Place f : found) if (f.id == p.id) take = false;
            if (take) found.add(p);
        }
    }

    private static int indexOf(byte[] d, byte[] w, int from) {
        outer:
        for (int i = from, last = d.length - w.length; i <= last; i++) {
            if (d[i] != w[0]) continue;
            for (int j = 1; j < w.length; j++) if (d[i + j] != w[j]) continue outer;
            return i;
        }
        return -1;
    }

    private static Place parse(String line) {
        String[] f = line.split("\t");
        return new Place(Long.parseLong(f[0]), f[1], f[2], f[3], Double.parseDouble(f[4]), Double.parseDouble(f[5]), f[6]);
    }

    /** The nearest place in the list with at least this many people, but none of those to skip; null if there is none within 300 km. */
    static Place nearest(Context c, double lat, double lon, int people, long... skip) throws IOException {
        byte[] d = data(c);
        double shrink = Math.cos(Math.toRadians(lat));
        double best = 7;    // (degrees of latitude) squared, about 300 km
        int bestAt = -1;
        int[] tab = new int[8];
        for (int i = 0; i < d.length; ) {
            int start = i, n = 0;
            while (d[i] != '\n') {
                if (d[i] == '\t' && n < 8) tab[n++] = i;
                i++;
            }
            i++;
            if (number(d, tab[6] + 1, tab[7]) < people) break;      // the list goes from big to small
            double a = number(d, tab[3] + 1, tab[4]) - lat;
            double o = Math.abs(number(d, tab[4] + 1, tab[5]) - lon);
            if (o > 180) o = 360 - o;
            o *= shrink;
            double far = a * a + o * o;
            if (far < best && !skipped(number(d, start, tab[0]), skip)) {
                best = far;
                bestAt = start;
            }
        }
        if (bestAt < 0) return null;
        int to = bestAt;
        while (d[to] != '\n') to++;
        return parse(new String(d, bestAt, to - bestAt, StandardCharsets.UTF_8));
    }

    private static boolean skipped(double id, long[] skip) {
        for (long s : skip) if (s == (long) id) return true;
        return false;
    }

    private static double number(byte[] d, int from, int to) {
        double v = 0, scale = 0;
        boolean minus = false;
        for (int i = from; i < to; i++) {
            if (d[i] == '-') minus = true;
            else if (d[i] == '.') scale = 1;
            else {
                v = v * 10 + (d[i] - '0');
                scale *= 10;
            }
        }
        if (scale > 1) v /= scale;
        return minus ? -v : v;
    }

    /** My location: the phone's position with the name of the nearest place. */
    static Place here(Context c, double lat, double lon, String zone) throws IOException {
        Place near = nearest(c, lat, lon, 0);
        return near == null ? new Place(Place.HERE, "My location", "", "", lat, lon, zone)
                : new Place(Place.HERE, near.name, near.region, near.country, lat, lon, zone);
    }

    /** Smaller places and other spellings, from Open-Meteo's place search. */
    static List<Place> online(String typed) throws IOException, JSONException {
        boolean hebrew = typed.matches(".*[\u05d0-\u05ea].*");
        return parseOnline(new JSONObject(Net.get("https://geocoding-api.open-meteo.com/v1/search?count=15&format=json&language="
                + (hebrew ? "he" : "en") + "&name=" + URLEncoder.encode(typed.trim(), "UTF-8"), null).body));
    }

    static List<Place> parseOnline(JSONObject o) throws JSONException {
        List<Place> found = new ArrayList<>();
        JSONArray a = o.optJSONArray("results");
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject r = a.getJSONObject(i);
            String cc = r.optString("country_code");
            if (r.optString("timezone").isEmpty()) continue;
            found.add(new Place(r.getLong("id"), r.getString("name"), r.optString("admin1"), cc,
                    r.getDouble("latitude"), r.getDouble("longitude"), r.getString("timezone")));
        }
        return found;
    }
}
