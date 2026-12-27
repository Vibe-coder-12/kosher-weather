package org.kosherweather;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import java.util.List;

/** Where the phone is, from Android itself (no Google services, which many kosher phones don't have). */
final class Locator {
    interface Found {
        /** null: it could not be found. */
        void at(Location where);
    }

    private static final long FRESH = 15 * 60_000L, WAIT = 45_000L;

    private Locator() { }

    static boolean allowed(Context c) {
        return c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                || c.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    /** Whether location is switched on in the phone's settings. */
    static boolean on(Context c) {
        LocationManager m = (LocationManager) c.getSystemService(Context.LOCATION_SERVICE);
        return m != null && (enabled(m, LocationManager.NETWORK_PROVIDER) || enabled(m, LocationManager.GPS_PROVIDER));
    }

    private static boolean enabled(LocationManager m, String provider) {
        try {
            return m.isProviderEnabled(provider);
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** Answers on the main thread, once: a recent position at once, else the first one that comes. */
    @SuppressLint("MissingPermission")      // allowed() is asked first
    static void find(Context c, Found found) {
        LocationManager m = (LocationManager) c.getSystemService(Context.LOCATION_SERVICE);
        if (m == null || !allowed(c)) {
            found.at(null);
            return;
        }
        Location best = null;
        List<String> providers = m.getProviders(true);
        for (String p : providers) {
            try {
                Location l = m.getLastKnownLocation(p);
                if (l != null && (best == null || l.getTime() > best.getTime())) best = l;
            } catch (RuntimeException e) {
                // needs the exact position, which was not allowed
            }
        }
        if (best != null && System.currentTimeMillis() - best.getTime() < FRESH) {
            found.at(best);
            return;
        }
        final Location old = best;
        Handler main = new Handler(Looper.getMainLooper());
        boolean[] done = {false};
        LocationListener listener = new LocationListener() {
            @Override
            public void onLocationChanged(Location l) {
                answer(l);
            }

            void answer(Location l) {
                if (done[0]) return;
                done[0] = true;
                main.removeCallbacksAndMessages(null);
                m.removeUpdates(this);
                found.at(l);
            }

            // Phones before Android 11 stop the app if these are missing
            @Override public void onStatusChanged(String p, int status, Bundle extras) { }
            @Override public void onProviderEnabled(String p) { }
            @Override public void onProviderDisabled(String p) { }
        };
        boolean asked = false;
        for (String p : new String[]{LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER}) {
            if (!providers.contains(p)) continue;
            try {
                m.requestLocationUpdates(p, 0, 0, listener, Looper.getMainLooper());
                asked = true;
            } catch (RuntimeException e) {
                // as above
            }
        }
        // Indoors the GPS may find nothing: then the last known position, however old, is better than none
        main.postDelayed(() -> {
            if (done[0]) return;
            done[0] = true;
            m.removeUpdates(listener);
            found.at(old);
        }, asked ? WAIT : 0);
    }
}
