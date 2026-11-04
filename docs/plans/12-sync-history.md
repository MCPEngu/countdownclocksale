# 12 — Sync history + drift stats

> **Status: done** (2026-10-27). Deviations from this spec:
> - Stored as `filesDir/sync_history.tsv` (tab-separated), break markers
>   are rows with server `#break`; recording installed by `SaleClockApp`.
> - Drift needs ≥ 10 syncs over ≥ 30 min (the UX table said 2 h).
> - Step threshold also adds both syncs' error bounds; DRIFT_PPM = 10.
> - `ACTION_TIME_CHANGED` also triggers an immediate resync.
> - Opened from the drawer (row above Settings), not Settings → Time (user request).
> - Not done: chart touch crosshair (phase 2), CSV export.

## Goal
Show *why* NTP matters: a graph of how far the phone's own clock is from
NTP over time, how fast it drifts, and how good each sync was.

## UX
- Settings → Thời gian → **Lịch sử đồng bộ** (opens a new fullscreen
  `SyncHistoryActivity`, container-transform from the row like About).
- Screen (ToolbarLayout + `RoundedLinearLayout` cards, `SettingsCard` style):
  1. **Summary card**
     - Lệch hiện tại: `+342 ms` (phone is behind/ahead — phrase as
       "Đồng hồ máy chậm 342 ms" / "nhanh 342 ms").
     - Tốc độ trôi: `+4.2 ms/giờ` (or "Chưa đủ dữ liệu" with < 2 h span /
       < 10 samples in the current segment).
     - Số lần đồng bộ, khoảng thời gian, sai số trung bình (±ms).
  2. **Chart card**: offset (y, ms) vs time (x), line + shaded ±errorBound
     band; vertical dashed line at segment breaks (clock jumps). Range
     selector: 1 giờ / 24 giờ / Tất cả (simple segmented control or
     `TabLayout` from sesl material).
  3. **Server card**: per server median RTT + count.
  4. **Xóa lịch sử** button (outline style, AGENTS button rules).
- Empty state: "Chưa có dữ liệu — mở đồng hồ để đồng bộ."

## Data

### Sample
```kotlin
data class SyncSample(
    val wallMillis: Long,   // NTP-corrected time of the sync (x axis)
    val offsetMs: Long,     // ntp - system
    val errorBoundMs: Long,
    val delayMs: Long,
    val server: String,
)
```

### Recording
- `TimeRepository.syncNowBlocking()` already has the `Result`; add an
  injectable `var onSample: ((NtpClient.Result, Long) -> Unit)?` invoked on
  success (keeps TimeRepository pure/testable). Benchmark samples are **not**
  recorded (different purpose).
- Resync happens every 60 s only while MainActivity is started → sparse data
  is expected and fine.

### Storage — `history/SyncHistoryStore.kt`
- File in `filesDir/sync_history.csv` (one line per sample, append-only);
  ring-trim to the last 5 000 samples / 30 days when loading or every 100
  appends. CSV beats SharedPreferences for append cost; no Room (avoid new
  deps fighting the sesl substitution).
- Writes on the sync worker thread (it's already a background thread);
  reads on a background thread in the activity.
- Parse defensively (skip malformed lines). Server names never contain `,`
  after `NtpClient.normalizeHost` — still quote or use `\t`.

### Analysis — `history/DriftAnalysis.kt` (pure, tested)
- **Segmenting**: Android itself steps the system clock (network time,
  user change, NITZ). Between consecutive samples, if
  `|Δoffset| > max(50 ms, 20 × expectedDrift × Δt)` or `Δt > 6 h`, start a new
  segment. Also listen to `Intent.ACTION_TIME_CHANGED` while the app runs and
  mark a break sample (`server = "#break"` or a flag column).
- **Drift rate**: weighted least-squares slope of offset vs wall time within
  the latest segment, weights `1 / errorBound²`; report ms/hour. Need ≥ 10
  samples spanning ≥ 30 min, else null.
- Summary stats: count, span, mean error bound, per-server median delay.

## Chart — `view/OffsetChartView.kt`
Custom `View` (Canvas), like `CountdownBarView` — no chart library:
- Auto-scale y with 10% padding, nice ticks (1/2/5 × 10ⁿ), labels with
  `NumberFormat` of the app locale; x labels HH:mm or dd/MM depending on
  range.
- Line in colorPrimary, band in primary @ 20% alpha, segment breaks dashed.
- Touch: drag shows a crosshair + value bubble (nice to have; phase 2).
- RTL: time still flows left→right (charts are not mirrored) — confirm with
  `ar` locale.
- Dark mode via theme attrs, not hardcoded colours.

## Activity wiring (AGENTS rule 12)
- `SyncHistoryActivity`: `prepareActivityTransformationTo()` before
  `super.onCreate`, `setCustomBackAnimation(binding.root)` after
  `setContentView`.
- SettingsActivity opens it with `transformToActivity(rowView, intent)` — the
  row view via `PreferencePositionCallback` +
  `findViewHolderForAdapterPosition`, same as the About row. Transition name
  `<name>.SyncHistoryActivity`.
- Manifest: `exported=false`.

## Files
- new: `history/SyncHistoryStore.kt`, `history/DriftAnalysis.kt`,
  `view/OffsetChartView.kt`, `SyncHistoryActivity.kt`,
  `layout/activity_sync_history.xml`
- new tests: `SyncHistoryStoreTest` (temp dir, trim, malformed lines),
  `DriftAnalysisTest` (synthetic linear drift + noise → slope within 5%,
  step jump → 2 segments, too few samples → null)
- edit: `TimeRepository.kt` (+test for `onSample`), `MainActivity.kt` (hook
  `onSample` → store; or do it in a tiny `App : Application` if one is
  added), `SettingsActivity.kt`, `preferences.xml`, `AndroidManifest.xml`,
  strings × 81

## Device verification
- Leave the app open 1–2 h on S947U → drift rate appears and is stable
  between reopenings.
- `adb shell date` / toggle auto time → segment break shown, slope not
  polluted.
- Chart in dark/light, `ar` RTL, Fold inner screen (wide — chart should use
  the width; cap card width like other settings screens).

## Open questions
- Export CSV / share? Easy add-on (`ACTION_SEND` with FileProvider) if wanted.
