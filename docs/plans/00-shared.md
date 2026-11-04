# 0 — Shared groundwork

## A. NTP second-boundary scheduler

### Why
`MainActivity.ticker` runs every 50 ms aligned to **system** ms
(`System.currentTimeMillis() % 50`), not to the NTP-corrected second. That is
fine for drawing, but a beep / vibration / flash must fire **on** the NTP
second boundary (±5 ms), otherwise the feature defeats the app's point.
Firing from `renderClock()` would land up to 50 ms late.

### Design
Pure helper (unit-tested), `time/SecondBoundary.kt`:

```kotlin
object SecondBoundary {
    /** ms from [nowNtp] until the next whole NTP second minus [leadMs] (≥ 0). */
    fun delayToNext(nowNtp: Long, leadMs: Int = 0): Long
    /** The second-of-minute (0..59) that the next boundary starts. */
    fun nextSecondOfMinute(nowNtp: Long, zone: TimeZone): Int
}
```
- When `leadMs` makes the delay negative (we are already inside the lead
  window), target the boundary after next — never fire twice for one second.
- Second-of-minute must use the device timezone like `renderClock()`
  (`Calendar`), but offsets are whole minutes everywhere that matters, so
  `Math.floorMod(nowNtp / 1000, 60)` is fine — note it in a comment and test a
  negative-offset zone anyway.

In `MainActivity` (or a small `CueScheduler` class owned by it):

```kotlin
private val boundaryRunner = object : Runnable { override fun run() { … } }
// schedule: handler.postAtTime(r, SystemClock.uptimeMillis() + delay)
```
- Started in `onStart`, removed in `onStop` (same as `ticker`), so it also
  runs in PiP (PiP activity is started) and stops when the user leaves.
- On each run: compute which second just started (re-read
  `TimeRepository.nowMillis()` — the handler can be late), dispatch cues for
  that second, then reschedule for the next boundary. If it woke > 150 ms late
  (device asleep / main thread blocked) **skip** cues for that second instead
  of beeping late.
- Re-arm when `TimeRepository` offset changes (sync listener) and when
  settings change (window size, lead).
- Main-thread `Handler` precision is ~1–4 ms on an idle UI thread; good
  enough. Do not use `Timer`/`ScheduledExecutor` (cue playback APIs want
  the main thread or are thread-safe anyway — keep it simple).

### Cue model (pure, tested) — `time/CountdownCues.kt`
```kotlin
enum class Cue { NONE, TICK, FINAL }
fun cueFor(secondOfMinute: Int, window: Int, enabled: Boolean): Cue
```
- `FINAL` at second 0 (the minute boundary — the sale moment).
- `TICK` at each second inside the window: `60 - window .. 59`
  (window = 3 → ticks at :57, :58, :59; final at :00).
- `NONE` otherwise, or when countdown is disabled.
- Must agree with `CountdownWindow.compute()` (same window definition) — add
  a test that every `TICK` second is `inWindow` there.

Consumers: #1 (sound/haptics) and #10 (flash) subscribe to the cue.

## B. String workflow (80 locales)

Every new user-facing string goes to `res/values/strings.xml` (Vietnamese,
unqualified) **and** every `res/values-*/strings.xml` (80 folders). Suggested:

1. Add the Vietnamese + English text first.
2. Use a throwaway script (scratchpad, not committed) that inserts the
   translated `<string>` lines into each locale file before `</resources>`.
3. Check: `grep -L "<name>" app/src/main/res/values-*/strings.xml` returns
   nothing for each new name; build must pass (aapt rejects bad escapes —
   watch `'` → `\'` and `%1$d` placeholders in every language).
4. Spot-check RTL (`ar`, `he`) with
   `adb shell cmd locale set-app-locales vn.timing.saleclock --locales ar`.

Technical strings (channel ids, keys) → `translatable="false"`.

## C. Settings placement

All new toggles live in `res/xml/preferences.xml` under existing categories
(no drawer items, no 3-dot menu — AGENTS.md). New prefs:

| Key | Type | Default | Category | Plan |
|-----|------|---------|----------|------|
| `cueSound` | switch | off | Đếm ngược | 1 |
| `cueVibrate` | switch | on | Đếm ngược | 1 |
| `cueLeadMs` | seekbar 0–300 step 10 | 0 | Đếm ngược | 1 |
| `flashAtZero` | switch | on | Đếm ngược | 10 |
| `showAccuracy` | switch | on | Thời gian | 6 |
| `syncHistory` | drawer row → screen | — | (drawer) | 12 |
| `addTile` | preference (13+) | — | Chung | 4 |

All read/written via `SettingsRepository` + `ClockSettings` fields; extend
`SettingsRepositoryTest`. Dependent rows (`cueLeadMs`) get
`app:dependency` / are disabled when both cue switches are off.
