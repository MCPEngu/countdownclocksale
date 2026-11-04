# 10 — Flash at :00

## Goal
A brief full-card flash exactly at the minute boundary, readable in
peripheral vision (split screen, PiP over the shopping app).

## UX
- Countdown category: **Nháy khi về 0** (switch, default on).
- At :00 (`Cue.FINAL`), the clock card's background flashes to the countdown
  colour (`countdownBarColor` or `R.color.countdown_green` when default) at
  ~60% alpha and fades out over ~300 ms (fast attack, ease-out decay).
- Main screen, PiP, compact pop-up, Flex mode — anywhere the card is visible.
- Respect "Remove animations": if `!ValueAnimator.areAnimatorsEnabled()`,
  skip the flash (or show a static 150 ms highlight without fade — decide;
  skipping is simplest). One flash per minute is far below photosensitivity
  limits (3/s), fine.

## Design
- Trigger from the boundary scheduler (00-shared.md) on `Cue.FINAL`, lead =
  0 (visual: the user should see it *at* :00, not early). The next frame
  after the post is ≤ 16 ms later — acceptable; don't over-engineer with
  Choreographer.
- Draw in the card's own overlay, not by changing its background:
  - `RoundedLinearLayout` clips to its rounded corners; a `GradientDrawable`
    with the same corner radius (`cornerRadius` = card's radius; PiP sets
    `roundedCorners = NONE` → radius 0) added to `binding.clockCard.overlay`
    with bounds = card size.
  - Animate the drawable's alpha with a `ValueAnimator` (0 → 153 in 40 ms,
    → 0 in 300 ms). Remove from overlay on end/cancel.
- **Morph conflicts** (AGENTS rule 13): during a posture/rail/fold morph the
  real card is alpha 0 and drawn in the root/SlidingPaneLayout overlay — skip
  the flash if `postureMorph` (or any morph) is running. Also cancel the
  flash in `rebindForNewScreen()` before the old binding is dropped (old
  card's overlay goes away with it anyway, but cancel the animator to avoid
  a leak).
- The text colour is unaffected; the green seconds span already exists.

## Files
- edit: `MainActivity.kt` (`flashCard()`, cancel in `onStop`/rebind),
  `SettingsRepository.kt` (`KEY_FLASH_AT_ZERO`), `SettingsActivity.kt`,
  `preferences.xml`, strings × 81.
- Could live in a tiny `anim/CardFlash.kt` if MainActivity is getting too
  big (it's 1350 lines) — preferred.

## Tests
- `SettingsRepositoryTest`: default on, persistence.
- Logic is visual; no JVM test beyond the cue model.

## Device verification
- `screencap` burst around :00 (~250 ms per shot on S947U is too slow) →
  use `screenrecord` and decode frames with GStreamer (`gi`) as in AGENTS.md;
  expect the flash starting within one frame of the clock showing `:00.0xx`.
- PiP: flash fills the PiP card edge-to-edge, no square corners leaking.
- Tabletop / book: flash only on the card, not across the hinge gap.
- Dark + light theme: green at 60% alpha readable in both; tweak alpha.
