package org.kosherweather;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.Locale;

/** A place whose weather can be shown. */
final class Place {
    /** The id of "my location", which moves with the phone. */
    static final long HERE = -1;

    /** The GeoNames number (BBC Weather uses the same numbers), or HERE. */
    final long id;
    final String name;
    /** The state, or a part of the UK; may be empty. */
    final String region;
    /** Two letters, such as GB. */
    final String country;
    final double lat;
    final double lon;
    /** Such as Europe/London. */
    final String zone;

    Place(long id, String name, String region, String country, double lat, double lon, String zone) {
        this.id = id;
        this.name = name;
        this.region = region;
        this.country = country;
        // About 1 km: enough for weather, and no weather service learns exactly where the phone is
        this.lat = Math.round(lat * 100) / 100.0;
        this.lon = Math.round(lon * 100) / 100.0;
        this.zone = zone;
    }

    boolean here() {
        return id == HERE;
    }

    /** Names the saved forecasts. My location's forecasts belong to where the phone was. */
    String key() {
        return here() ? String.format(Locale.US, "here_%.2f_%.2f", lat, lon) : Long.toString(id);
    }

    String countryName() {
        if (country.equals("PS")) return "";    // the region says it
        return country.isEmpty() ? "" : new Locale("", country).getDisplayCountry(Locale.ENGLISH);
    }

    /** The line under the name: "NY, United States". */
    String where() {
        String c = countryName();
        String r = country.equals("PS") ? (region.equals("GZ") ? "Gaza" : region.equals("WE") ? "West Bank" : region) : region;
        return r.isEmpty() ? c : c.isEmpty() ? r : r + ", " + c;
    }

    JSONObject json() throws JSONException {
        return new JSONObject().put("id", id).put("name", name).put("region", region).put("country", country)
                .put("lat", lat).put("lon", lon).put("zone", zone);
    }

    static Place from(JSONObject o) throws JSONException {
        return new Place(o.getLong("id"), o.getString("name"), o.optString("region"), o.optString("country"),
                o.getDouble("lat"), o.getDouble("lon"), o.optString("zone", "UTC"));
    }
}
