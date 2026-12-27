# Kosher Weather

An Android weather app where you choose who makes the forecast. It has drawn weather symbols only:
there are no photos, no video, no links, no advertisements and no browser.

## Download

| | App | Download |
|---|---|---|
| <img src="icon.png" width="56" alt="Blue icon with a gold border and the sun behind a rain cloud"> | **Kosher Weather** (Android 8 or newer) | [KosherWeather.apk](https://github.com/Vibe-coder-12/kosher-weather/releases/download/apk-latest/KosherWeather.apk) |

To install, open the download link on the phone and open the file. Android may ask to allow
installing from the browser. A newer version installs over the old one.

## The sources

| Source | What it gives |
|---|---|
| Best match | A mix of several, picked for each place; the app names the main one |
| BBC Weather | 3 days, without the hours |
| Met Office | The UK's weather service, 7 days |
| Yr (Norway) | The Norwegian weather service, 9 days |
| ECMWF | The European weather centre, 10 days |
| US Weather Service | US places only, 7 days, with its warnings |
| NOAA GFS | The American world forecast, 10 days |
| DWD | The German weather service, 7 days |
| Canada | The Canadian weather service, 10 days |

Best match, Met Office, ECMWF, NOAA GFS, DWD and Canada come through
[Open-Meteo](https://open-meteo.com). None of these services made or approved this app.

## What the app does

- **Now, Hours and Days**, with a 24-hour graph and a page of more details.
- **Compare** shows what the different sources say about the same place.
- **Places:** search 170,000 towns, or use the phone's location, and keep the ones you want.
- **The source** is shown on every page and can be changed there.
- **Units:** °C or °F, km or miles an hour, millimetres or inches, 12 or 24 hours.
- **Widget** for the home screen, and a **morning notification** if you turn it on (not on Shabbos
  or Yom Tov).
- **Keypad phones:** up/down or 2/8 move, left/right or 4/6 change tab or day, OK or 5 chooses, 1/3
  change place, 0 updates, * chooses the source, # searches, Menu opens the settings.

**Your location** stays on the phone, except that the weather services are asked about a point
rounded to about 1 km. The app has no account and no tracking of its own.

Sunrise and sunset are approximate: do not use them for zmanim.

## What is in this repository

| File or folder | What it is |
|---|---|
| `app/src/main/java/org/kosherweather/` | The app's code (Java) |
| ↳ `Sources.java`, `Net.java` | The weather services, and downloading from them (from nowhere else) |
| ↳ `Forecast.java`, `Sky.java`, `Advice.java`, `Sun.java`, `Units.java` | The forecast and what is worked out from it |
| ↳ `Places.java`, `Place.java`, `Locator.java` | The places and the phone's location |
| ↳ `WeatherActivity.java`, `Symbol.java`, `Graph.java` | The screen, the keypad keys, the symbols and the graph |
| ↳ `Outside.java` | The widget and the morning notification |
| ↳ `Store.java` | What the app keeps on the phone |
| `app/src/main/assets/places.z` | The list of places, made by `tools/make_places.py` |
| `icon.png` | The app's icon, for this page |
| `build.gradle`, `settings.gradle`, `gradle.properties`, `app/build.gradle`, `.github/workflows/` | How GitHub builds the APK |
| `CLAUDE.md` | Detailed technical notes for working on the code |
| `LICENSE`, `THIRD-PARTY.md` | The licence, and those of the data made by others |

## Copyright

Copyright (C) 2026 Vibe-coder-12. All rights reserved. You may download the finished app and run it for personal use. You may not copy,
change, share or sell the code or the app without written permission. The full terms are in
[LICENSE](LICENSE). The forecasts and places come from others and keep their own licences: see [THIRD-PARTY.md](THIRD-PARTY.md).

## Caution

The copyright holder has not had this program legally checked, and does not know whether any
part of it, or the forecasts it shows, infringes anyone's copyright or other
rights. No promise is made that it does not. Whoever downloads or uses it does so at their
own risk.

If you believe that something here infringes your rights, please open an issue on this
repository so that it can be looked at and, if needed, removed.
