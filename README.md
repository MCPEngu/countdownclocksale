# Countdown Clock Sale

An Android millisecond clock built with Samsung OneUI Design (`oneui-design` and SESL) and synchronized over SNTP (UDP port 123) for timing flash sales and exact-second drops.

## Features

- **Direct SNTP sync** — Queries `time.cloudflare.com`, `time.google.com`, `pool.ntp.org`, or a custom NTP host over UDP/123 without HTTP time APIs. Takes three samples per server, selects the lowest error bound (`delay / 2 + root dispersion`), and includes a built-in latency benchmark.
- **Frame-paced display** — On Android 13+, schedules rendering against `Choreographer.postVsyncCallback` using each frame's `expectedPresentationTimeNanos`, so second transitions appear on the first frame at or after the NTP boundary.
- **Tap-to-cycle precision** — Tap the clock to switch between whole seconds (`18:15:39`), tenths (`18:15:46.9`), and milliseconds (`18:15:55.731`).
- **Countdown bar and zero flash** — Sweeps across the final 1–10 seconds of each minute (configurable) and optionally flashes the clock card background on the `:00` frame.
- **Accuracy badge and sync history** — Displays `±error · last sync` beneath the clock and logs samples to `sync_history.tsv` with drift rate (ms/hour), an interactive offset chart, server median latencies, and automatic break markers when system time changes (`ACTION_TIME_CHANGED`).
- **Picture-in-Picture and Quick Settings tile** — Enters a 2.39:1 floating PiP window via the minimize button or Quick Settings tile so the clock stays visible over shopping apps.
- **Samsung OneUI Design and foldables** — Built with [oneui-design](https://github.com/tribalfs/oneui-design) (`0.9.20+oneui8`) and Samsung SESL libraries (`ToolbarLayout`, `NavDrawerLayout`, `AppInfoLayout`, rounded `CardItemView` cards, and OneUI `theming-meta` palette support). Adapts across cover/inner displays, split-screen/pop-up windows, and Flex mode (tabletop and book postures) via `androidx.window`.
- **Theming and localization** — Light, dark, and system themes, customizable colors per clock component (hour, minute, seconds, fraction, bar, flash), and ~80 languages with in-app and Android 13+ per-app language selection.

## Installing

### Requirements

- Android 8.0 (API 26) or newer (`targetSdk` 36)
- Network access for NTP sync (`INTERNET` and `ACCESS_NETWORK_STATE` permissions only)

### From an APK

1. Download from [Releases](https://github.com/mcpengu1/countdownclocksale/releases) or build `app-debug.apk` (see [Compiling](#compiling)).
2. Install via ADB:
   ```bash
   adb install -r app/build/outputs/apk/debug/app-debug.apk
   ```
   Or copy the APK to your device, open it from a file manager, and allow installation from unknown sources if prompted.

## Compiling from source

### Prerequisites

- **JDK 21** (OpenJDK 21 or Eclipse Temurin 21)
- **Android SDK** with the following packages installed:
  - `platforms;android-37.1` (required by `oneui-design`; `compileSdk = 37`, `compileSdkMinor = 1`)
  - `platforms;android-36`
  - `build-tools;37.0.0`
  - `platform-tools`

You can install the SDK packages using `sdkmanager`:

```bash
sdkmanager --install \
  "platform-tools" \
  "build-tools;37.0.0" \
  "platforms;android-36" \
  "platforms;android-37.1"
```

### Configure environment

Set `JAVA_HOME` and `ANDROID_HOME` (or point `sdk.dir` in `local.properties` to your SDK path):

```bash
export JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64
export ANDROID_HOME=$HOME/android-sdk
```

Or in `local.properties`:

```properties
sdk.dir=/path/to/android-sdk
```

### Build

The project uses the Gradle wrapper (Gradle 9.7.1, AGP 9.3.2 with built-in Kotlin 2.4):

```bash
./gradlew :app:assembleDebug
```

The debug APK is written to:

```text
app/build/outputs/apk/debug/app-debug.apk
```

To build a minified release APK or App Bundle (R8 enabled; configure `keystore.properties` or `RELEASE_STORE_FILE` / `RELEASE_STORE_PASSWORD` / `RELEASE_KEY_ALIAS` / `RELEASE_KEY_PASSWORD` for signed builds, or push a `v*` tag to trigger an automated GitHub Release):

```bash
./gradlew :app:assembleRelease :app:bundleRelease
```

### Build with Docker

If you do not want to install JDK 21 and Android SDK 37.1 locally, `Dockerfile` includes an `sdk-base` stage with the exact toolchain:

```bash
docker build --target sdk-base -t countdownclocksale-sdk .
docker run --rm -v "$PWD":/workspace -w /workspace countdownclocksale-sdk \
  ./gradlew --no-daemon :app:assembleDebug
```

## Tests and checks

Run the JVM unit tests:

```bash
./gradlew :app:testDebugUnitTest
```

Include live UDP queries against public NTP servers:

```bash
NTP_LIVE=1 ./gradlew :app:testDebugUnitTest
```

Generate the JaCoCo coverage report and check the 80% instruction/line coverage gate:

```bash
./gradlew :app:jacocoTestCoverageVerification
```

## Project layout

```text
app/src/main/java/com/mcpengu1/countdownclocksale/
├── MainActivity.kt         # Clock display, PiP, Flex mode, and navigation drawer
├── SettingsActivity.kt     # NTP server, countdown window, colors, theme, and language
├── SyncHistoryActivity.kt  # Drift stats, offset chart, and per-server latency
├── AboutActivity.kt        # App info and open-source licenses
├── SaleClockApp.kt         # Application entry point; hooks sync history and time-change receiver
├── anim/                   # Container transforms, layout morphing, and :00 card flash
├── history/                # TSV history store and weighted least-squares drift analysis
├── settings/               # SharedPreferences-backed SettingsRepository
├── time/                   # SNTP client, frame pacing, countdown window, and sync badge logic
└── view/                   # CountdownBarView and OffsetChartView custom views
```
 
## Credits

- [OneUI Design](https://github.com/tribalfs/oneui-design) — Tribalfs (MIT License)
- [SESL AndroidX](https://github.com/tribalfs/sesl-androidx) & [SESL Material Components](https://github.com/tribalfs/sesl-material-components-android) — Tribalfs, Samsung, Google (Apache License 2.0)
- [AndroidX Core SplashScreen](https://developer.android.com/jetpack/androidx/releases/core) — Google (Apache License 2.0)
- [Sudoku](https://github.com/Lemkinator/Sudoku) & [Common-Utils](https://github.com/Lemkinator/common-utils) — Leonard Lemke / Lemkinator (Apache License 2.0), used as reference for activity transitions, predictive back, and design-picker patterns

## License

Licensed under the [Apache License 2.0](https://www.apache.org/licenses/LICENSE-2.0).