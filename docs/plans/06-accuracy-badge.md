# 6 — Accuracy badge

> **Status: done** (2026-10-27). Deviations from this spec:
> - Units and relative ages come from ICU (`LocalizedUnits`), so the badge
>   format `±%1$s · %2$s` is not translated; under 10 s shows ICU's "now"
>   (vi "bây giờ") rather than "vừa xong".
> - A resync in flight keeps showing the last offset (no "Đang đồng bộ…"
>   flash every minute); "Đang đồng bộ…" only before the first success.

## Goal
Show, on the clock card, how trustworthy the displayed milliseconds are:
uncertainty and sync age — and make a failed/stale sync obvious.

## UX
A single small line under the clock (above the countdown helper), muted
colour, ~12 sp:

| State | Text (vi) | Colour |
|-------|-----------|--------|
| Synced, age < 3 min | `±12 ms · 30 giây trước` | secondary text |
| Synced, age ≥ 3 min (resync failing/paused) | `±12 ms · 5 phút trước` | amber |
| Syncing, no prior offset | `Đang đồng bộ…` | secondary |
| Failed, kept old offset | `Lỗi đồng bộ · dùng lệch cũ (5 phút trước)` | amber |
| Failed, no offset | `Chưa đồng bộ · đang dùng giờ máy` | red |
| NTP off | `Giờ hệ thống` | secondary |

- Setting **Hiện độ chính xác** (Thời gian category, default on).
- Hidden in PiP and `compactUi` (no room). In Flex mode the badge stays in the
  card (it's content, not a control).
- Not tappable (the whole card already cycles precision on tap).
- `±` value = `errorBound` from the last successful sync (already computed:
  `delay / 2 + rootDispersion`).

## Design

### TimeRepository
Add `@Volatile var lastSuccessNanos: Long?` (monotonic, set on `Synced`),
plus `lastSuccessErrorBound`. Monotonic so a system clock jump doesn't make
the age negative. Reset in `resetForTest()`. Tests in `TimeRepositoryTest`.

### Pure formatter — `time/SyncBadge.kt`
```kotlin
data class Badge(val level: Level, val errorBoundMs: Long?, val ageMs: Long?, val kind: Kind)
enum class Level { NORMAL, WARN, ERROR }
enum class Kind { SYNCED, SYNCING, FAILED_KEPT, FAILED_NONE, SYSTEM }
fun compute(state: SyncState, isNtp: Boolean, ageMs: Long?, errorBoundMs: Long?): Badge
```
Thresholds as constants (`STALE_MS = 3 × RESYNC_INTERVAL`). Unit-test every
row of the table. Android string formatting stays in the activity.

### Rendering
- New `AppCompatTextView` `@+id/syncBadge` in `activity_main.xml` inside
  `clockCard` below `clockText`.
- Update at most once per second (track the last rendered whole second in
  `renderClock()`), and immediately from the `TimeRepository` listener.
- Relative age: `android.icu.text.RelativeDateTimeFormatter.getInstance(
  resources.configuration.locales[0])` → localised "30 giây trước" in all 80
  locales without new plural strings. (Avoid `DateUtils` — it may use the
  system locale instead of the per-app locale.) Under 10 s → "vừa xong"
  (formatter's `Direction.PLAIN, AbsoluteUnit.NOW`).
- Format string: `<string name="accuracy_badge">±%1$d ms · %2$s</string>`
  and the other states — all × 81 locales.
- Colours: add `badge_warn` / `badge_error` to `colors.xml` (+ night).

### Layout side effects (check carefully — AGENTS rule 13)
- `fitClockText()` tabletop fill subtracts every visible child — the badge is
  one more; verify the clock still fills.
- Book layout description wrapping; morph draws children live, so the badge
  morphs with the card automatically.
- `applyPipUiState()` must hide it alongside `tapToAdjust`/`countdownBarHelper`.
- `rebindForNewScreen()` re-inflates → initial render must happen in
  `bindViews()`.

## Files
- new: `time/SyncBadge.kt`, `SyncBadgeTest`
- edit: `TimeRepository.kt` (+test), `MainActivity.kt`, `activity_main.xml`,
  `SettingsRepository.kt`, `SettingsActivity.kt`, `preferences.xml`,
  `colors.xml`, strings × 81

## Device verification
- Airplane mode → wait 3 min → amber; first launch in airplane mode → red.
- `ar` locale: relative time + `±` render correctly RTL.
- Fold cover ↔ inner, tabletop, book, pop-up 220dp, PiP (hidden).
