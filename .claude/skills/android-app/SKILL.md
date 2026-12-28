---
name: android-app
description: Build, test, change and run the Android apps in android-app/ (Weather - forecast, overview, map, home screen widgets; Alarm, shown as ps-clock - clock, stopwatch and alarms that play Spotify; ps-spotify - Spotify albums and playlists in folders; ps-chess - chess openings to explore and train, endgame lessons and exercises; ps-mastermind - the code-breaking game). Use for any work on the Android app, its widgets or its map, for adding another Android app, for emulator or phone setup, for Spotify sign-in or playback problems, and for dev container or proxy problems with Gradle.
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

The script builds a copy in `~/android-build`. Don't run Gradle in `android-app/` from the container: the Windows mount is slow, and Android Studio writes Windows-only settings there (`local.properties`, `gradle/gradle-daemon-jvm.properties`), which the script leaves out. It also stops the Gradle daemon afterwards, which would otherwise hold several GB of WSL memory. Lint results: `~/android-build/<module>/build/reports/lint-results-debug.txt`.

## See the screens without a device

```bash
bash .claude/skills/android-app/scripts/render.sh /tmp/shots         # Weather; uses live forecasts
bash .claude/skills/android-app/scripts/render.sh /tmp/shots alarm   # Alarm; also tests ring, snooze and stop
bash .claude/skills/android-app/scripts/render.sh /tmp/shots ps-spotify   # also tests moving, undo and backup
bash .claude/skills/android-app/scripts/render.sh /tmp/shots ps-chess   # also plays on the board, by taps and drags
bash .claude/skills/android-app/scripts/render.sh /tmp/shots ps-mastermind   # also plays a lost and a won game
```

Runs `scripts/RenderTest.kt` (or `AlarmRenderTest.kt`, `FoldersRenderTest.kt`, `ChessRenderTest.kt`, `MastermindRenderTest.kt`) with Robolectric in a throwaway copy and writes PNGs. Edit that test to cover the screen being changed, then look at the images. It can also drive the UI with Compose test calls (click, type, wait). WebView content, so the map, stays blank here.

For the map page use a headless browser; `scripts/map-test.mjs` explains the setup in its header. HTML text does not show in its screenshots (no fonts), so read labels from the DOM.

## Weather module (`com.quantithaca.weather`)

| File | Contents |
|---|---|
| `MainActivity.kt` | Tabs (Overview, Forecast, Map), city row, shared page layout |
| `OverviewPage.kt` | All cities by 7 days: max, min, precipitation, sun hours |
| `ForecastChart.kt` | Charts of the last 6 and next 24 hours, and of 7 days; drawn on a Canvas |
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

## Alarm module (`com.quantithaca.psspotify`)

Shown as **ps-clock** on the phone (`app_name`). The module is still `:alarm`, and the package and redirect URI have other names that are registered with Spotify: don't rename them without updating the dashboard.

| File | Contents |
|---|---|
| `Alarm.kt` | `Alarm`, `Music`, next ring time, random pick, `AlarmStore` (every save reschedules) |
| `AlarmScheduler.kt` | `setAlarmClock`, and the receivers for due alarms, restarts and clock changes |
| `RingService.kt` | Foreground service while ringing: Spotify, or the alarm tone as fallback |
| `SpotifyPlayer.kt` | Playback through the installed Spotify app (App Remote SDK, `libs/*.aar`) |
| `SpotifyApi.kt` | Web API through the shared `:spotify` module: search, own playlists, recently played, sorting |
| `Clock.kt` | Current time and stopwatch |
| `TimeField.kt` | Typing the hour and minute digit by digit |
| `MainActivity.kt` | Main page, Try alarm, saving, asking for Spotify's permission |
| `EditPage.kt` | Alarm page with its save dialog, and the "Add from Spotify" page |
| `RingActivity.kt` | Ringing screen with Stop and Snooze |

### Behaviour the user chose

- Main page from top to bottom: current time with seconds, stopwatch (start, stop, reset), alarms.
- No analogue clock and no choice of days: an alarm rings once, then switches itself off.
- Time fields: the first digit replaces the old value, the second completes it, a third starts again (07, then 1, 10, 2).
- "Try alarm" sits to the right of "Add from Spotify". Going back from an unsaved alarm asks whether to save it.
- Music page: Songs/Playlists switch, sorted by last use or A–Z. An empty search box shows own playlists or recently played songs. Spotify only reports the last 50 songs played, so "Last used" leaves the rest in Spotify's order.
- Snooze is 10 minutes; ringing stops after 60. Each entry in an alarm's list is equally likely, whatever a playlist's length.

### Spotify setup

1. Create an app at developer.spotify.com/dashboard with the Web API and Android SDK. Playback needs Spotify Premium and the Spotify app on the phone.
2. Redirect URI: `quantithaca-ps-spotify://callback`. URI schemes can't contain underscores.
3. Package `com.quantithaca.psspotify` with the SHA-1 of the signing key: on Windows, `.\gradlew :alarm:signingReport`, `Variant: debug`. Each PC, and the container, has its own debug key. The dashboard seemed to reject a package name with an underscore.
4. Client ID in `spotifyClientId` in `gradle.properties`. The client secret isn't needed and must not go there.

**Policy:** Spotify's developer policy forbids alarm functionality without its written approval, even for private use. Raise this before the app is published or shared.

To reinstall on every source change, run `.\gradlew -t :alarm:installDebug` on Windows (not yet confirmed to work there).

### Things that are easy to break

- **An alarm must always make a sound.** Every Spotify failure ends in `playTone`; `SilenceWatch` covers the case where Spotify reports success but nothing plays.
- **Before the first unlock** after a restart only device-protected storage works and Spotify can't run, so the tone rings.
- **Volume:** Spotify uses the media volume. The service sets it to the alarm volume's level and restores it afterwards.
- **Two permissions:** the Web API sign-in and Spotify's own permission to control playback (`app-remote-control`). A ringing alarm can't ask for the second, so `MainActivity.allowPlayback` does it on connect, Try alarm and Save.
- **Changing `SCOPE`** makes everyone sign in again. Tell the user.
- **Don't use `skipToIndex`:** for some playlists it silently does nothing (spotify/android-sdk issue 339). Shuffle, play, then skip instead.
- **Random order:** the app picks the next song itself just before one ends, instead of filling Spotify's queue, which would leave songs behind in it.
- **Password manager prompts:** the time fields use `KeyboardType.Number`, not `NumberPassword`, and autofill is off for the window; otherwise NordPass can pop up.

### When the alarm tone rings instead of Spotify

The ringing screen shows the reason, with the exact error in brackets. More detail is in Logcat under `SpotifyPlayer` and `RingService`.

| Message | Fix |
|---|---|
| `UserNotAuthorizedException` | Tap Try alarm and allow playback; if it stays, connect Spotify again |
| `AuthenticationFailedException` | Compare package name, SHA-1 and redirect URI with the dashboard |
| `NotLoggedInException`, `OfflineModeException` | Log in, or turn off offline mode, in the Spotify app |
| "accepted the request but played nothing" | Check in the Spotify app that the playlist plays there |

Real sign-in, search and playback can't be tested in the container; ask the user to use Try alarm on the phone. As of December 2026 the user hadn't yet confirmed that playback works.

## ps-spotify module (`com.quantithaca.psfolders`)

Spotify's albums and playlists in one folder tree, with playback through the Spotify app. Spotify itself only allows playlists in folders, and moving them is awkward; that is why this app exists.

The package, the redirect URI and the property `spotifyFoldersClientId` keep the app's first name, ps-folders: ps-clock already has the `psspotify` package, and two apps can't share one.

| File | Contents |
|---|---|
| `Folders.kt` | Immutable folder tree and placements by URI; undo returns to the previous one |
| `FolderStore.kt` | `folders.json`, folder pictures, backup files, and caches of Spotify's data: `library.json` and `tracks/` (songs per album or playlist opened) |
| `Library.kt` | Web API requests and parsing |
| `Player.kt` | App Remote connection, playback controls |
| `Model.kt` | State and actions behind all screens; `list` filters, searches and sorts |
| `FolderPage.kt`, `MovePage.kt`, `ItemPage.kt`, `MainActivity.kt` | Screens, notices, mini player |

`android-app/spotify/` is a library module with the sign-in and requests for both Spotify apps, so test both after changing it. It can't contain the App Remote `.aar`, which stays in `alarm/libs`.

### Behaviour the user chose

- Press and hold to select, then Move; no drag and drop. Each item is in one folder only.
- Everything not in a folder is under Unsorted. The user started fresh, without importing Spotify's folders.
- A mini player, but no search of Spotify's catalogue: that stays in the Spotify app.
- "Select all" takes albums and playlists, not folders. Deleting a folder moves its contents up a level.
- Folders and music are set apart by headings and a gap, on a plain black background; the user turned down a grey block and a dividing line.
- Folder style (⋮ on the Library page): a list, or square tiles with the name and, in small print and brackets, the number of things inside. The three dots on tiles are small too. Search results are always a list.
- Tapping the song in the mini player opens the Spotify app, on whatever page it last showed.
- Folder pictures are chosen by the user from the phone (⋮ > Choose picture). Generating them with the Claude API was considered and dropped.

### Dashboard

Its own app in the Spotify dashboard, separate from the alarm's, with the Web API and Android SDK:

- Redirect URI `quantithaca-ps-folders://callback`
- Package `com.quantithaca.psfolders` with the SHA-1 of the installed build: from `.\gradlew :ps-spotify:signingReport`, or from the app's own error message
- Client ID in `spotifyFoldersClientId` in `gradle.properties`; never the secret, which looks the same

### Things that are easy to break

- **Never call `.await()` on a Spotify `CallResult`.** It is the SDK's blocking function and freezes the app for good, as answers arrive on the main thread. An extension function of that name is silently ignored in its favour. Use `result()` in `Player.kt`; `PlayerTest` covers this.
- **`UserNotAuthorizedException`** ("complete the auth-flow") can mean that the dashboard has another package name or SHA-1 (spotify/android-sdk issue 384). The library still loads then, as the browser sign-in doesn't check them. This happened here, and correcting the dashboard got past it. The app shows the values of the installed build.
- **Spotify's API has no folders,** so these exist only in this app. Uninstalling loses them unless exported.
- **Placements outlive items** that disappear from Spotify; don't clean them up when refreshing.
- **Unused pictures** are deleted only at the next start, as undoing may need them. Backups contain the pictures.
- **Requests are limited** by Spotify, without published numbers: the library refreshes by itself at most once an hour.
- **Songs are listed only for the user's own playlists;** Spotify refuses others with 403 or 404.
- **Playback stays on the device Spotify is using;** the user asked for this. Everything is played through the Web API, which targets the active device. Only if it answers 404 (none active) does the app switch to the phone.
- **Without internet,** the stored library and the songs of anything opened before are shown, and playing is tried through the Spotify app (App Remote). On the user's phone Spotify refused that offline (26 December 2026), so the app then opens the album in Spotify, which works. Developers report that it may accept with its own offline mode on.
- **Recognising "no internet":** look through the whole chain of causes for `UnknownHostException` (`tryOnline`), as coroutines can wrap an exception in a copy of itself.
- **Which albums are downloaded** is not available to other apps.
- **Shuffle** picks the first song itself: through the Web API, shuffling only affects the songs after it.
- **Starting at a track** goes through the Web API (`/me/player/play` with an offset), as `skipToIndex` is unreliable.
- **Policy:** Spotify forbids replicating its core experience without approval. Raise this before the app is published or shared.

### Render test

- Dialogs with a text field never come to rest in Robolectric, whatever the app does, so names are set through `Model`.
- Pictures loaded by Coil arrive late, so wait for them before a screenshot. The test also sets `allowHardware(false)` as a precaution.
- All parts run in one test: Android's view model factory gives later tests the first one's application, and so its files.

### Not yet confirmed on the phone (27 December 2026)

Confirmed by the user: sign-in, loading the library, playing an album (before playback moved to the Web API), and Open in Spotify without internet. Still open; update this list when the user reports back:

- Playing on another active device without moving to the phone
- Shuffle, starting at a chosen song, and the mini player: its buttons, also while another device plays, and tapping the song
- Without internet: stored songs shown, the album opening in Spotify after Play, and whether Play works directly with Spotify's offline mode on
- The dialogs for naming folders, and choosing a folder picture
- Whether playlists inside Spotify's own folders are listed; some forum users say the API leaves them out
- ps-clock after its sign-in code moved to `:spotify`: still signed in, Try alarm works

## ps-chess module (`com.quantithaca.pschess`)

A personal chess trainer: explore and train openings and endgames. Works without internet.

| File | Contents |
|---|---|
| `Position.kt` | Chess rules: legal moves, FEN, and writing moves as Nf3 |
| `Book.kt` | Opening book: positions with their games, search, families and variations |
| `Run.kt` | An opening training session, without Android parts: modes, mistakes, repetition, clock |
| `Model.kt` | State behind the opening screens, engine, sound setting, stored progress |
| `Engine.kt` | Runs Stockfish as a separate program and talks UCI |
| `Endgames.kt` | Reads lessons and exercises; random positions |
| `Practice.kt`, `Rush.kt` | An exercise against the engine, and the endgame rush, both without Android parts |
| `EndgameModel.kt` | State behind the endgame screens |
| `BoardView.kt`, `Sounds.kt` | The board all pages share: taps, drags, slides, arrows, sounds |
| `ExplorePage.kt`, `TrainPage.kt` | Opening screens |
| `EndgamePage.kt`, `EndgameExplorePage.kt`, `RushPage.kt` | Endgame screens |
| `MainActivity.kt` | Header with areas and tabs, shared page layout |

### Behaviour the user chose

- Two areas, Openings and Endgames, each with an Explore and a Train tab.
- **Phone's back button:** takes back a move instead of quitting. During an endgame exercise it leaves the exercise, as taking back counts as failing.
- **Arrow at the top left:** leaves an endgame page at once, whatever was played (`Endgames.leave`). From an explored exercise it returns to the exercise.
- **End of an opening line:** without a clock (Learn, Survival) the run waits, so that the line can be looked through; Continue goes on. Timed modes go on by themselves.
- **Endgame exercises:** Take back and Explore are always offered but mark the attempt as failed. So do Show move and a wrong move, which was our addition. One can play on; the latest attempt counts. Exploring after solving is free.
- **Many exercises, increasingly difficult.** In the basic mates the lone king should start away from the rim where possible.
- Moves make a sound; the speaker button turns it off.

### Openings

- **Names:** `openings.tsv`, Lichess' list of 3,865 named openings (CC0). A named variation can still be a bad one.
- **Games:** `games.txt`: 3.44 million games, December 2024 to November 2025, from the Lichess Elite Database (2500+ against 2300+, no bullet), 15 moves deep, moves with at least 100 games. The numbers show what is popular online, which isn't always what is best.
- **Loading:** the row number is the position's id; board positions are worked out only when needed, to keep the start quick.
- **Training, most played lines:** the player's moves are the most played ones, against all likely replies, 6 own moves deep (constants in `Run.kt`). Own moves with a share of 15% or more are right too: a rush goes on from there, Learn asks for the line's move without penalty.
- **Training, named variations:** the target line is named. Another book move gets one warning before it counts as a mistake; several lines of the same name are all accepted. A line is learned after two plays in a row without a mistake.

### Endgames

- **Explore:** 20 lessons, and free play that shows for every move whether it wins, draws or loses.
- **Train:** a series of exercises per lesson (Easy, Medium, Hard), mixed exercises from the easiest unsolved ones up, random positions with chosen pieces, and the rush, where only one move is right.
- **Judging moves:** 2.5 pawns or more counts as won. Up to 4 pieces this is exact, from the tables in `assets/syzygy` (4.4 MB, copied to the app's files at first use); with more it relies on the search.
- **Game history:** give the engine the moves since the start, not just the position, or its hints run into repetitions.
- **Difficulty:** moves to mate, or else how often only one to three moves are good enough.

### Generated files

The scripts are in `ps-chess/tools/`. All but `build_sounds.py` need the Python package `chess`; each script's header has its command.

| Script | Makes | Notes |
|---|---|---|
| `build_openings.py` | `openings.tsv` | |
| `build_games.py` | `games.txt` | Needs `database.nikonoel.fr` in `squid.conf`, 1 GB of downloads, 4 minutes |
| `check_endgames.py <Stockfish>` | nothing; checks `endgames.txt` | Run after every change to the lessons. Hand-written positions are often wrong |
| `build_exercises.py <Stockfish> [lesson]` | `exercises.txt` | About 20 minutes for all, so run it in the background. Includes the exercises in `endgames.txt`; rerun after changing those |
| `build_puzzles.py` | `puzzles.txt` | 2 minutes |
| `build_sounds.py` | `res/raw/*.wav` | |

### Testing

`<Stockfish>` is a Linux build: `stockfish-ubuntu-x86-64-avx2.tar` from the Stockfish 16 release on GitHub. It isn't in the repo.

```bash
export STOCKFISH=<path to the Linux program>   # without it, the engine tests are skipped
bash android-app/container-build.sh :ps-chess:testDebugUnitTest :ps-chess:lintDebug :ps-chess:assembleDebug
bash .claude/skills/android-app/scripts/render.sh /tmp/shots ps-chess
ALL_EXERCISES=1 bash android-app/container-build.sh :ps-chess:testDebugUnitTest   # after changing exercises; 3 minutes
```

The engine then plays both sides of the exercises: normally the easiest and hardest of each lesson, with `ALL_EXERCISES` all of them.

### Things that are easy to break

- **The user builds from the same folder at any time.** Add an asset before the code that reads it: a missing one closes the app at the start, which happened.
- **Held piece:** it has its own painters in `BoardView.kt`. With shared ones, the identical piece also grew on the phone; the render test, which draws in software, may not show that.
- **Sounds** use the media volume, so they are heard in silent mode too. `BoardView` plays one for each move forward, also the opponent's.
- **`useLegacyPackaging`** is required, or the engine isn't installed as a file and can't be started.
- **Engine:** arm64 only; on an x86 emulator the app says that it can't run. In the openings it thinks for at most 20 seconds per position, and only while Explore is visible.
- **16 KB warning** from Android about the engine file: harmless on the user's phone. Fixing it means compiling Stockfish with the NDK.
- **Progress** is stored by position, so exercises can be reordered without losing it.

### Licences

Stockfish is GPL-3.0 (`licenses/`, `jniLibs/arm64-v8a/libstockfish.so`, 42 MB): raise this before the app is shared. The pieces are by Colin M.L. Burnett (BSD).

### Not yet confirmed on the phone (28 December 2026)

A screenshot showed the engine evaluating an opening. Still open; update this list when the user reports back:

- The held piece no longer enlarging its twin
- How the sounds sound; they were generated without being heard
- Endgames: exercises, free play, rush, and the arrow
- The start, after the crash caused by the missing file

## ps-mastermind module (`com.quantithaca.psmastermind`)

Port of `quantsseus-dash/pages/3_Mastermind.py`: 4 holes, 6 colours, 10 guesses. Works without internet.

- `Game.kt` has the rules and the stored form, without Android; `Model.kt` stores the game after every move; `MainActivity.kt` has the screen.
- Tapping a hole of the current row selects it (ringed), also to replace its peg; tapping it again empties it. A tapped colour goes into the selected hole, then the next empty one is selected.
- Two buttons, "New game" and "New game (duplicate colors)", instead of a setting (the user asked for this). "Play again" keeps the kind of game.
- **Duplicate mode allows repeated colours, it doesn't guarantee them:** each hole is drawn at random, so 360 of the 1,296 codes (28%) still have four different colours. It once looked broken to the user for this reason; pressing each button 1,000 times in the render test (27 December 2026) gave 726 codes with a repeat in duplicate mode and none in the normal one. Guaranteeing a repeat was offered, not asked for.
- **Scoring with duplicates:** each peg of the code is matched once, so a colour earns as many marks as the smaller of its counts in the code and in the guess. Black goes first: code R G B Y, guess R R P P gives 1 black and no white.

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
