package org.kosherweather;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/** What is kept on the phone: the saved places, the choices, and the last forecasts. */
final class Store {
    private static final long KEEP = 7 * 24 * 3600_000L;

    final SharedPreferences prefs;
    private final File folder;

    Store(Context c) {
        prefs = c.getSharedPreferences("weather", Context.MODE_PRIVATE);
        folder = new File(c.getFilesDir(), "forecasts");
        folder.mkdirs();
    }

    List<Place> places() {
        List<Place> all = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs.getString("places", "[]"));
            for (int i = 0; i < a.length(); i++) all.add(Place.from(a.getJSONObject(i)));
        } catch (JSONException e) {
            all.clear();
        }
        return all;
    }

    void places(List<Place> all) {
        JSONArray a = new JSONArray();
        try {
            for (Place p : all) a.put(p.json());
        } catch (JSONException e) {
            return;
        }
        prefs.edit().putString("places", a.toString()).apply();
    }

    private File file(String key) {
        return new File(folder, key + ".json");
    }

    synchronized Forecast load(String key) {
        try {
            return Forecast.from(new JSONObject(new String(Files.readAllBytes(file(key).toPath()), StandardCharsets.UTF_8)));
        } catch (IOException | JSONException | RuntimeException e) {
            return null;
        }
    }

    synchronized void save(String key, Forecast f) {
        File part = file(key + ".part");
        try (FileOutputStream out = new FileOutputStream(part)) {
            out.write(f.json().toString().getBytes(StandardCharsets.UTF_8));
        } catch (IOException | JSONException e) {
            part.delete();
            return;
        }
        part.renameTo(file(key));
    }

    /** Forecasts over a week old are no use to anyone. */
    synchronized void tidy() {
        File[] all = folder.listFiles();
        if (all != null) for (File f : all) if (System.currentTimeMillis() - f.lastModified() > KEEP) f.delete();
    }
}
