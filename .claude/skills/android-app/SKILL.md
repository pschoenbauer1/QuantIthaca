---
name: android-app
description: Build, test, change and run the Android apps in android-app/ (currently Weather - forecast, overview, map, home screen widgets). Use for any work on the Android app, its widgets or its map, for adding another Android app, for emulator or phone setup, and for dev container or proxy problems with Gradle.
---

# Android apps in this repo

`android-app/` is one Gradle project (Kotlin, Jetpack Compose) with one module per app. `weather/` is the first; it began as a port of `quantsseus-dash/pages/1_Weather.py`.

## Who does what

- **Dev container:** edit, build, unit test, lint, render screens. It has no `/dev/kvm`, no USB and only an allowlisted proxy, so it cannot run an emulator or reach a phone.
- **Windows:** Android Studio runs the app on the emulator or phone. Open the `android-app` folder itself, not the repo root.

A successful build or render is not proof that something works on a device. Say which was checked.

## Build

```bash
bash android-app/container-build.sh                    # unit tests, lint, debug APK
bash android-app/container-build.sh testDebugUnitTest  # any Gradle tasks
```

The script builds a copy in `~/android-build`. Don't run Gradle in `android-app/` from the container: the Windows mount is slow, and Android Studio writes Windows-only settings there (`local.properties`, `gradle/gradle-daemon-jvm.properties`), which the script leaves out. It also stops the Gradle daemon afterwards, which would otherwise hold several GB of WSL memory. Lint results: `~/android-build/weather/build/reports/lint-results-debug.txt`.

## See the screens without a device

```bash
bash .claude/skills/android-app/scripts/render.sh /tmp/shots   # needs network: uses live forecasts
```

Runs `scripts/RenderTest.kt` with Robolectric in a throwaway copy and writes PNGs. Edit that test to cover the screen being changed, then look at the images. It can also drive the UI with Compose test calls (click, type, wait). WebView content, so the map, stays blank here.

For the map page use a headless browser; `scripts/map-test.mjs` explains the setup in its header. HTML text does not show in its screenshots (no fonts), so read labels from the DOM.

## Weather module (`com.quantithaca.weather`)

| File | Contents |
|---|---|
| `MainActivity.kt` | Tabs (Overview, Forecast, Map), city row, shared page layout |
| `OverviewPage.kt` | All cities by 7 days: max, min, precipitation, sun hours |
| `ForecastChart.kt` | Today and 7-day charts, drawn on a Canvas |
| `CitiesPage.kt`, `City.kt` | Search, add and remove cities; `CityStore` keeps the list |
| `Forecast.kt` | Open-Meteo request, parsing, weather codes and symbols |
| `WeatherWidget.kt` | Widget layouts, `ForecastStore` cache, `WidgetUpdateJob` |
| `WidgetConfigActivity.kt` | City choice when a widget is added |
| `WeatherMap.kt`, `assets/map/` | WebView and the bundled map page |

There is no server: the phone calls Open-Meteo directly, without a key. Its free service is for non-commercial use.

### Things that are easy to break

- **Rain:** `rain` excludes showers in some weather models and includes them in others. `parseForecast` adds `showers` and caps the sum at `precipitation`.
- **Stored forecasts** may come from an older app version, so read newly added JSON fields as optional.
- **Time zones:** use the forecast's zone, not the phone's. The overview matches days by date because cities can be a day apart.
- **Widget sizes:** each size is a `WeatherWidgetWxH` subclass with its own `weather_widget_info_WxH.xml`, a manifest receiver and an entry in `PROVIDERS`. The layout follows the actual size, not the class.
- **Widget taps:** the city name moves to the next city; anywhere else opens that city's forecast.
- **City icons:** the four original cities have drawings, mapped by id in `City.icon`; others show their initial. Added cities have the numeric Open-Meteo geocoding id.

### Map

- Data: `https://openmeteo.s3.amazonaws.com/data_spatial/ecmwf_ifs/`, about 0.2 MB per time step. Do not use `data-spatial.open-meteo.com`: it is reserved for Open-Meteo's own site.
- Base map: OpenFreeMap dark style, no key.
- `useSAB: false` in `map.js` is required; without it no weather loads where `SharedArrayBuffer` is unavailable, as in WebView.
- The WebView needs `MATCH_PARENT` layout params, or the page gets height 0 and the map is invisible while the buttons still show.
- Slider: hourly for 6 hours, then every 3 hours, up to 72 hours. Rain is the rate for the hour before the time shown.
- Temperature colours: blue below 0 °C, green from 0 to 20, yellow to red above.
- **Licence:** the bundled `@openmeteo/weather-map-layer` is GPL-2.0. Raise this before the app is published or shared.

## Add another app

1. Create `android-app/<name>/` with its own `build.gradle.kts`, `namespace` and `applicationId`, following `weather/`.
2. Add `include(":<name>")` to `settings.gradle.kts`.
3. Build, then sync Gradle in Android Studio and choose the new run configuration.

## Dev container

`.devcontainer` is mounted read-only in the container, so give the user the exact edits to make on Windows.

- **Dockerfile:** JDK 21, `rsync`, Android SDK in `/opt/android-sdk`, and Gradle's proxy settings in `~/.gradle/gradle.properties` (Java ignores `HTTPS_PROXY`). Needs a container rebuild.
- **squid.conf:** Gradle needs `.gradle.org`, `repo.maven.apache.org`, `dl.google.com` and `release-assets.githubusercontent.com`. The app's data needs `.open-meteo.com`; testing the map needs `openmeteo.s3.amazonaws.com` and `tiles.openfreemap.org`. Only updating the map libraries or installing the headless browser needs `registry.npmjs.org`. Apply with `docker restart quantithaca_devcontainer-proxy-1`; no rebuild needed.

## Phone and emulator help

- **Pairing over Wi-Fi:** Developer options > Wireless debugging > Pair device with QR code, and in Android Studio's device dropdown "Pair Devices Using Wi-Fi". Same network, no VPN.
- **Debugging options greyed out:** check the main Developer options switch, Samsung Auto Blocker, Android Advanced Protection, or a work-managed phone (don't work around that one).
- **Emulator stuck starting:** try Cold Boot, then check that Windows Hypervisor Platform is on and that `vmmemWSL` isn't using most of the memory.
- **New widget sizes not listed:** restart the phone, or reinstall the app.
