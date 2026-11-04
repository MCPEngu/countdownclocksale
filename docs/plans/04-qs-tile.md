# 4 — Quick Settings tile

## Goal
One tap from the notification shade → the clock floats in PiP over whatever
app is open. No need to open the app and press "Thu nhỏ".

## UX
- Tile label **Đồng hồ nổi**, icon: monochrome clock (new 24dp vector
  `ic_tile_clock.xml`; can reuse the monochrome launcher artwork's clock
  outline).
- Tap:
  - App not running / in background → app opens and goes straight into PiP
    (no full-screen flash if possible; the splash is skipped like
    `restartIntoPip()` already does).
  - Already in PiP → do nothing (or bring PiP to front — no API; nothing).
- Tile state: `STATE_ACTIVE` while MainActivity is in PiP, else
  `STATE_INACTIVE`. Subtitle (29+): none, keep it simple.
- Settings → Chung: **Thêm vào Cài đặt nhanh** (Android 13+, hidden below)
  → `StatusBarManager.requestAddTileService(...)` system prompt.

## Design

### Service
```xml
<service android:name=".tile.ClockTileService"
    android:exported="true"
    android:label="@string/tile_label"
    android:icon="@drawable/ic_tile_clock"
    android:permission="android.permission.BIND_QUICK_SETTINGS_TILE">
    <intent-filter>
        <action android:name="android.service.quicksettings.action.QS_TILE" />
    </intent-filter>
    <meta-data android:name="android.service.quicksettings.TOGGLEABLE_TILE"
        android:value="true" />
</service>
```
`onClick()`: build the launch intent and call
`startActivityAndCollapse(PendingIntent)` on 34+ (the `Intent` overload
throws on 34+ targeting 34+), `startActivityAndCollapse(Intent)` below.
If the device is locked, wrap in `unlockAndRun { … }`.

### Launch intent — the tricky part
AGENTS.md: launching with a plain `-n` intent stacks a **second**
MainActivity on the task (root intent mismatch) → 2 instances in PiP. So:
- Intent = exactly the launcher intent: `ACTION_MAIN` +
  `CATEGORY_LAUNCHER` + component + `FLAG_ACTIVITY_NEW_TASK` +
  `FLAG_ACTIVITY_RESET_TASK_IF_NEEDED` (what the launcher sends). This brings
  an existing task forward **without** delivering the intent (no
  `onNewIntent`, extras lost).
- Therefore pass the request out-of-band: a process-wide flag, like the
  existing `pipOnNextLaunch` companion var. The tile service runs in the app
  process, so:
  ```kotlin
  MainActivity.requestPipOnShow()   // sets a companion flag + timestamp
  ```
  and MainActivity consumes it in `onWindowFocusChanged(true)` (same place
  `pipOnLaunch` is consumed today) → `enterPip()`. Expire the request after
  ~5 s so a stale flag doesn't PiP a later normal launch.
- Cold start (process dead): the flag is set in the freshly created process
  before the activity starts → `onCreate` sees it; skip
  `configureSplashScreen` like `pipOnLaunch` does.
- Go through `enterPip()`, not `startPip()` directly, so the
  `restartIntoPip()` big-screen logic (PipReentryState) still applies.

### Tile state updates
- `onStartListening()`: read a process-wide `MainActivity.inPip` (set in
  `onPictureInPictureModeChanged`/`onCreate`) → update tile.
- When PiP state changes, call
  `TileService.requestListeningState(context, ComponentName(...))`.

## Files
- new: `tile/ClockTileService.kt`, `res/drawable/ic_tile_clock.xml`
- edit: `AndroidManifest.xml`, `MainActivity.kt` (request flag, consume,
  `inPip`), `SettingsActivity.kt` + `preferences.xml` (add-tile row),
  strings × 81 (`tile_label`, `add_tile_title`, `add_tile_summary`)

## Tests
- Pure: request expiry logic (`PipRequest.isFresh(nowUptime)`) if extracted.
- Rest is device-only.

## Device verification
1. Add tile via the Settings row (13+) and via shade edit.
2. App killed (`am force-stop`) → tap tile → one PiP window, no full-screen
   instance left behind: `dumpsys activity activities | grep saleclock`.
3. App in background (Home) → tap → PiP. App in Recents only → same.
4. Already in PiP → tap → still exactly one PiP.
5. Fold inner screen after having used PiP on the cover → PiP opens at the
   small size (restartIntoPip path) — `grep PipReentryState`.
6. Locked device → unlock prompt, then PiP.
7. BAL: if PiP entry from the tile-launched activity is blocked
   (`callingUidHasVisibleNotPinnedActivity`), check logcat for
   `Background activity launch blocked`.

## Open questions
- Long-press the tile opens app settings by default — fine; could point it to
  `SettingsActivity` via `ACTION_QS_TILE_PREFERENCES` intent filter.
