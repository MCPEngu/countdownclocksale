# 1 — Sound + haptic countdown

## Goal
While waiting for a sale, the user looks at the shopping app, not the clock.
Give them a time-signal: short ticks on each countdown second and a
distinct, stronger cue exactly at :00 — on the NTP second, not system time.

## UX
- Countdown category in Settings gets:
  - **Âm thanh đếm ngược** (switch, default off): beeps.
  - **Rung đếm ngược** (switch, default on): haptics.
  - **Phát sớm** (seekbar 0–300 ms, step 10, default 0): "Phát tín hiệu sớm
    hơn N ms để bù độ trễ phản xạ / mạng." Shifts *all* cues earlier. Hidden or
    disabled when both switches are off.
- Cues: `TICK` (short, ~1 kHz, 60 ms / light tick vibration) on each second
  of the window; `FINAL` (~2 kHz, 180 ms, louder / heavy click or 80 ms buzz)
  at :00. Window = existing `countdownWindow` (1–10 s).
- Runs on the main screen **and in PiP**; stops when the app is left
  (`onStop`), exactly like the visual countdown.
- Cues only when the countdown itself is enabled (`countdownEnabled`).
- Optional "Thử" (test) row that plays TICK, TICK, FINAL — nice for checking
  volume; low priority.

## Design

### Scheduling
Use the boundary scheduler + `CountdownCues.cueFor()` from `00-shared.md`,
with `leadMs = settings.cueLeadMs + outputLatencyMs` for sound, and
`leadMs = settings.cueLeadMs` for vibration (haptic latency is a few ms;
measure — see verification). Simplest: two independent scheduled runnables
(sound, haptic) since leads differ, or one runnable at the smaller lead that
posts the other with `postAtTime`.

### Sound — `cue/CuePlayer.kt` (new package `cue/`)
- Generate PCM in code (no audio asset, no licensing): 16-bit mono 48 kHz
  sine with 5 ms fade-in/out (avoids clicks). Two buffers: tick, final.
- `AudioTrack` in `MODE_STATIC`, built once per cue via `AudioTrack.Builder`:
  - `AudioAttributes.USAGE_ASSISTANCE_SONIFICATION`,
    `CONTENT_TYPE_SONIFICATION`
  - `setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)` (API 26 =
    minSdk, OK).
  - Replay: `stop()`; `reloadStaticData()`; `play()` — or
    `setPlaybackHeadPosition(0)` then `play()`. Keep tracks alive while the
    activity is started; `release()` in `onStop`.
- Output latency estimate for the lead: start from
  `AudioManager.getProperty(PROPERTY_OUTPUT_FRAMES_PER_BUFFER)` × 2 / sample
  rate, plus a fixed constant measured on the S947U (see verification).
  Store the constant in the companion; don't expose it in UI (the user-facing
  `cueLeadMs` is for reaction time).
- Silent / vibrate ringer mode: SONIFICATION follows the ringer on most
  devices — respect it (user muted the phone deliberately). Document this in
  the switch summary ("Theo âm lượng hệ thống").
- Don't request audio focus (cues are < 200 ms and should mix over the
  shopping app / music).

### Haptics — same `CuePlayer`
- `VIBRATE` permission (normal, install-time) in the manifest.
- `Vibrator` from `VibratorManager` (31+) / `getSystemService(Vibrator)`.
- TICK: `VibrationEffect.createPredefined(EFFECT_TICK)` (29+) else
  `createOneShot(20, DEFAULT_AMPLITUDE)`.
- FINAL: `createPredefined(EFFECT_HEAVY_CLICK)` or `createOneShot(80, 255)`.
- Use `VibrationAttributes.USAGE_TOUCH`? No — touch haptics are dropped when
  "Touch feedback" is off; use `USAGE_ALARM`? Too strong semantically. Start
  with plain `vibrate(effect)` (USAGE_UNKNOWN), verify it fires with touch
  feedback off on One UI.

### Settings plumbing
- `SettingsRepository`: `KEY_CUE_SOUND`, `KEY_CUE_VIBRATE`, `KEY_CUE_LEAD_MS`
  + fields on `ClockSettings` + tests.
- `preferences.xml`: two `SwitchPreferenceCompat` + one `SeekBarPreferencePro`
  (`app:seekBarMode="level_bar"` — AGENTS rule 9; listen via
  `onNewValueUnsafe<Int>`). SeekBarPreferencePro has no step attribute in
  some versions — if not, store 0..30 and multiply by 10.
- `MainActivity.onSettingsChanged()` re-arms the scheduler.

## Files
- new: `time/SecondBoundary.kt`, `time/CountdownCues.kt`, `cue/CuePlayer.kt`
- new tests: `SecondBoundaryTest`, `CountdownCuesTest`
- edit: `MainActivity.kt` (start/stop/re-arm in `onStart`/`onStop`/settings
  listener/sync listener), `SettingsRepository.kt`, `SettingsActivity.kt`,
  `preferences.xml`, `AndroidManifest.xml` (VIBRATE), strings × 81

## Tests (JVM)
- `delayToNext`: exact boundary (0 → 1000 or 0? decide: at exactly x.000
  the *current* second already started → next = +1000), mid-second, lead
  bigger than remaining → next+1 boundary, lead = 0.
- `cueFor`: window 1, 3, 10; second 0 → FINAL; 56 with window 3 → NONE;
  disabled → NONE; consistency with `CountdownWindow.compute`.

## Device verification
1. Accuracy of the FINAL cue vs the NTP second: `screenrecord` with audio isn't
   available; instead log `TimeRepository.nowMillis() % 1000` inside the cue
   callback (`Log.d("CueDebug")`, remove before release) — expect ≤ 5 ms
   after `1000 - lead`.
2. Audio output latency: record the phone speaker with another device next to
   a known reference (time.is on a laptop) **or** use the loopback-free
   estimate above; tune the constant once. Note the measured value in
   AGENTS.md.
3. PiP: cues continue; leave app (Home) → cues stop.
4. Ringer silent: no sound, vibration still works.
5. Fold: fold/unfold mid-countdown (`cmd device_state state 0/3`) — no double
   cue, no missing cue (rebindForNewScreen must not restart the scheduler
   twice; it's activity-owned, not view-owned, so it shouldn't).

## Open questions
- Should cues also work with the screen off / app in background? Needs a
  foreground service — out of scope here.
- Tick on every second of a 10 s window may be annoying; option to tick only
  the last 3? Decide after trying it.
