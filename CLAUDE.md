# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## What this is

**Kosher Weather** (package `org.kosherweather`, own key): an Android weather app where the reader chooses the source. By design, as in the other kosher apps: no videos, no photos, no links, no browsing; drawn weather symbols are fine. Made to work on small keypad phones too (about 320×403 dp). Plain Java, no libraries at all, Android 8 and up.

## Files (app/src/main/java/org/kosherweather)

- `Sources.java`: the list of sources, and reading what each one sends. Best match, Met Office, ECMWF, NOAA GFS, DWD and Canada come through Open-Meteo (free for non-commercial apps without ads; model names as in its docs, e.g. `dwd_icon_seamless`). Yr is asked directly (must honour `Expires` and send `If-Modified-Since`; at most 4 decimals; hours, then steps of 6 hours). US Weather Service directly, US only, with its warnings. BBC Weather: only its public RSS feeds (3 days + the last measurement, no hours).
- BBC quirks: places are GeoNames numbers, but many have no page (404), then the nearest bigger towns are tried and the one that worked is kept (prefs `bbc`). A 503 "Content is not present in Cache" means ask again after 2 seconds. The forecast has often no wind, and the evening's "Tonight" no maximum.
- Best match: `bestIs` names the service that comes first in that country, from the table in Open-Meteo's docs (its answers don't say). Recheck now and then.
- No native code, so 32-bit, 64-bit and 16 KB-page phones all work. targetSdk 34, so Android 15+ doesn't draw the app under the status bar.
- `Net.java`: downloads only from the hosts in `HOSTS`, https only; redirects are checked too.
- `Places.java`: 170,000 towns in `assets/places.z` (GeoNames, made by `tools/make_places.py` from the PyPI package geonamescache; `RENAME`/`EXTRA` there hold heimish names), searched as bytes; "Search for more" asks Open-Meteo's place search. `Place` rounds positions to 2 decimals (about 1 km).
- `Locator.java`: Android's own location, no Google services.
- `Forecast.java`: °C, km/h, mm; NaN = not given. `daysFromHours` for Yr and the US service. `Sky.java`: WMO numbers, and words/names to numbers. `Symbol.java`: the drawn symbols. `Sun.java`: sunrise/sunset (not for zmanim, the app says so).
- `Units.java`: numbers in the reader's units. `Advice.java`: rain outlook, parts of a day, and what "More details" (page DETAILS, from a button on Now) shows. `Graph.java`: 24-hour graph.
- `Outside.java`: the home screen widget and the optional morning notification (off at first; never on Shabbos or Yom Tov; only about 10 seconds allowed, so after 8 the saved forecast is used).
- On purpose: no Hebrew dates, no Shabbos card, no tips such as "take an umbrella"; the source must be visible and changeable on every page (the bar under the tabs).
- `Store.java`: prefs `weather` (places, source, units) and `files/forecasts/<place>_<source>.json`.
- `WeatherActivity.java`: the one screen. Tabs Now, Hours, Days, Compare, Places; over them a day, Sources, Settings, Search, About. Downloads when older than 20 minutes (others in Compare and Places: an hour), only while the app is open. Keys: 2/8 or up/down move, 4/6 or left/right tabs (on one day: the day before/after, as the arrows and a sideways swipe do), OK/5 choose, 1/3 previous/next place, 0 update, * source (on a place: move/remove), # search, Menu settings.

No source that needs a key: a key could be taken out of a public APK.

## Building

Every push (any branch) runs `.github/workflows/build-apk.yml`: `gradle assembleRelease`. From `main`, the signed APK replaces the `apk-latest` release: https://github.com/Vibe-coder-12/kosher-weather/releases/download/apk-latest/KosherWeather.apk. Changes to `.md` files and the licence don't start a build. A failed build's log goes to the `build-log` branch. The signing key must never be in git: it is the repository secret `SIGNING_KEY` ("password:base64 of the .jks"), so each APK installs over the last. Without the secret the APK gets a debug key and is not released. The version number is the run number + 200.

When the sources, series, features or files change, update `README.md` too.
