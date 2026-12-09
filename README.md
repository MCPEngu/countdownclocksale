<div align="center">

<img src="docs/assets/icon.png" width="128" alt="Countdown Clock Sale icon">

# Countdown Clock Sale

A millisecond clock for flash sales. It syncs straight to NTP servers, so the second you see is the second the server sees.

[![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white)](#requirements)
[![License](https://img.shields.io/badge/license-Apache%202.0-blue)](LICENSE)
[![Release](https://img.shields.io/github/v/release/MCPEngu/countdownclocksale?include_prereleases)](https://github.com/MCPEngu/countdownclocksale/releases)

[Download](https://github.com/MCPEngu/countdownclocksale/releases) · [Build from source](#compiling-from-source) · [Features](#features)

</div>

<!-- Screenshots: add PNGs to docs/screenshots/ and uncomment.
<p align="center">
  <img src="docs/screenshots/clock.png" width="24%" alt="Clock with countdown bar">
  <img src="docs/screenshots/pip.png" width="24%" alt="Picture-in-Picture window">
  <img src="docs/screenshots/history.png" width="24%" alt="Sync history chart">
  <img src="docs/screenshots/fold.png" width="24%" alt="Flex mode on a foldable">
</p>
-->

## Why

Phone clocks drift by tens or hundreds of milliseconds, and most "exact time" sites read a time from an HTTP API, which adds its own delay. This app asks NTP servers over UDP port 123, picks the sample with the smallest error bound, and draws each frame against that corrected time.

Tap the clock to change precision:

| Whole seconds | Tenths | Milliseconds |
| --- | --- | --- |
| `18:15:39` | `18:15:46.9` | `18:15:55.731` |

## Features

**Timing**
- **Direct SNTP sync.** Queries `time.cloudflare.com`, `time.google.com`, `pool.ntp.org` or a custom host. Takes three samples per server and keeps the lowest error bound (`delay / 2 + root dispersion`). Includes a latency benchmark.
- **Frame-paced display.** On Android 13+, rendering is scheduled with `Choreographer.postVsyncCallback` and each frame's `expectedPresentationTimeNanos`. A new second appears on the first frame at or after the NTP boundary, never before it.
- **Accuracy badge.** Shows `±error · last sync` under the clock. It turns orange when the last sync is old or failed.

**Countdown**
- **Countdown bar.** Sweeps across the last 1–10 seconds of each minute (configurable).
- **Flash at zero.** Optionally flashes the clock card on the `:00` frame.
- **Picture-in-Picture.** The minimize button or Quick Settings tile opens a 2.39:1 floating clock over your shopping app.

**History**
- **Sync history.** Every successful sync goes to `sync_history.tsv`. The history screen shows drift in ms/hour, an offset chart you can scrub, and median latency per server.
- **Clock change detection.** If the device time is changed (`ACTION_TIME_CHANGED`), the app marks a break and resyncs.

**Interface**
- **Samsung OneUI.** Built with [oneui-design](https://github.com/tribalfs/oneui-design) (`0.9.20+oneui8`) and SESL.
- **Foldables.** Handles cover and inner displays, split-screen, pop-up windows and Flex mode (tabletop and book) through `androidx.window`.
- **Theming and languages.** Light, dark or system theme, per-component clock colors, and about 80 languages with per-app language selection on Android 13+.

## Installing

### Requirements

- Android 8.0 (API 26) or newer (`targetSdk` 36)
- Network access for NTP sync (`INTERNET` and `ACCESS_NETWORK_STATE` permissions only)

### From an APK

1. Download from [Releases](https://github.com/MCPEngu/countdownclocksale/releases) or build `app-debug.apk` (see [Compiling from source](#compiling-from-source)).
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