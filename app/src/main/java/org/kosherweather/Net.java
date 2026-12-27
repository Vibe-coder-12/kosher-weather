package org.kosherweather;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/** Downloads, from the weather services in this list and nowhere else. */
final class Net {
    private static final Set<String> HOSTS = new HashSet<>(Arrays.asList(
            "api.open-meteo.com", "geocoding-api.open-meteo.com", "api.met.no",
            "weather-broker-cdn.api.bbci.co.uk", "api.weather.gov"));
    private static final int MOST = 8_000_000;

    /** The service answered, but not with a forecast. */
    static final class Refused extends IOException {
        final int code;

        Refused(int code) {
            super("answer " + code);
            this.code = code;
        }
    }

    static final class Reply {
        /** Null when nothing changed since the last time (answer 304). */
        String body;
        /** When a new one is worth asking for (0: not said). */
        long expires;
        String modified;
    }

    private Net() { }

    static Reply get(String address, String modifiedSince) throws IOException {
        URL url = new URL(address);
        for (int hop = 0; hop < 3; hop++) {
            if (!url.getProtocol().equals("https") || !HOSTS.contains(url.getHost())) throw new IOException("not a weather service");
            HttpURLConnection c = (HttpURLConnection) url.openConnection();
            try {
                c.setInstanceFollowRedirects(false);
                c.setConnectTimeout(15_000);
                c.setReadTimeout(20_000);
                c.setRequestProperty("User-Agent", "KosherWeather/1.0 (Android app org.kosherweather)");
                if (modifiedSince != null) c.setRequestProperty("If-Modified-Since", modifiedSince);
                int code = c.getResponseCode();
                if (code >= 301 && code <= 308 && code != 304 && c.getHeaderField("Location") != null) {
                    url = new URL(url, c.getHeaderField("Location"));       // checked again above
                    continue;
                }
                Reply r = new Reply();
                r.expires = c.getHeaderFieldDate("Expires", 0);
                r.modified = c.getHeaderField("Last-Modified");
                if (code == 304 && modifiedSince != null) return r;
                if (code != 200 && code != 203) throw new Refused(code);
                try (InputStream in = c.getInputStream()) {
                    ByteArrayOutputStream out = new ByteArrayOutputStream(1 << 16);
                    byte[] b = new byte[1 << 14];
                    for (int n; (n = in.read(b)) > 0; ) {
                        out.write(b, 0, n);
                        if (out.size() > MOST) throw new IOException("too long");
                    }
                    r.body = new String(out.toByteArray(), StandardCharsets.UTF_8);
                }
                return r;
            } finally {
                c.disconnect();
            }
        }
        throw new IOException("moved too often");
    }
}
