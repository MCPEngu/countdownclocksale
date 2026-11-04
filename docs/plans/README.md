# Feature plans

Specs for the next batch of features. Each file is self-contained: goal, UX,
design, files to touch, tests, device verification, open questions.
Read `AGENTS.md` first — every rule there still applies (strings in all 80
locales, `TimeRepository.nowMillis()` only, PiP/fold rules, OneUI widgets).

| # | Plan | Size | Depends on |
|---|------|------|------------|
| 0 | [Shared groundwork](00-shared.md) — ✅ cue model done (with 10); the visual clock now draws on presentation time (`FramePacing`), so 10 doesn't use a Handler scheduler — 1 still needs its audio/haptic scheduler (`SecondBoundary.delayToNext` was dropped as unused) and the `cueSound`/`cueVibrate`/`cueLeadMs` prefs | S | — |
| 1 | [Sound + haptic countdown](01-sound-haptics.md) | M | 0 |
| 10 | ✅ [Flash at :00](10-flash.md) — done | S | 0 |
| 6 | ✅ [Accuracy badge](06-accuracy-badge.md) — done | S | — |
| 4 | [Quick Settings tile](04-qs-tile.md) | S–M | — |
| 12 | ✅ [Sync history + drift stats](12-sync-history.md) — done | M–L | 6 (`lastSuccessNanos`) |

## Suggested order

0 → 1 → 10 → 6 → 4 → 12

- 1 and 10 share the boundary scheduler from 0, so do them together.
- 6 adds `TimeRepository` sync-age tracking that 12 reuses.

## Common checklist per feature

- [ ] Pure logic in `time/` or a new pure file, with JVM unit tests
      (`./gradlew ... :app:testDebugUnitTest`)
- [ ] New prefs only through `SettingsRepository` (+ `SettingsRepositoryTest`)
- [ ] New user-facing strings in `values/` (Vietnamese) **and** all
      `values-*/` folders (see 00-shared.md)
- [ ] Works in: phone, PiP, Fold cover/inner, Flex tabletop/book, pop-up < 220dp
- [ ] Build `:app:assembleDebug`, install, verify on SM-S947U + SM-F966U
- [ ] Update `AGENTS.md` (feature list + any new pitfall learned)
