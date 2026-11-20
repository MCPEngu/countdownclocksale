package com.mcpengu1.countdownclocksale.time

/**
 * When the clock draws, in NTP time *as presented* — the moment a frame
 * reaches the screen, not when it is rendered (that is ~1–3 frames
 * earlier). Each frame shows the time it will be on screen; a new
 * [STEP_MS] step (and so a new second) shows on the first frame presented
 * at or after it — at most one frame late, never early (seeing :00 early
 * would mean clicking early).
 */
object FramePacing {

    /** The millisecond digits advance this often (20 updates a second). */
    const val STEP_MS = 50L

    /** Wake this long before the frame expected at the next step: a frame, plus scheduling jitter. */
    const val WAKE_EARLY_MS = 20L

    /** A second shown this late (ms after its boundary) isn't cued anymore. */
    const val MAX_CUE_LATE_MS = 150L

    /** How long after :00 the fast frame rate is kept (the flash's bright part). */
    const val CRITICAL_AFTER_MS = 300

    /**
     * The last [window] seconds of a minute and the start of the next: the
     * display is asked for its fastest frame rate, so the first frame after
     * each step comes sooner (8 ms at 120 Hz instead of 17 at 60 Hz). Also
     * with the countdown bar off — :00 is the moment either way. Asked a
     * second early: the frame that switches the refresh rate is presented
     * late (+20.7 ms measured, 2026-10-28) — not on a second that counts.
     */
    fun isCritical(second: Int, millis: Int, window: Int): Boolean =
        second >= 59 - window.coerceAtLeast(1) || (second == 0 && millis < CRITICAL_AFTER_MS)

    /** Draw a frame presented at [presentNtp] — or wait for the next frame? */
    fun shouldDraw(presentNtp: Long, nextStep: Long): Boolean = presentNtp >= nextStep

    /** The step after the one a frame presented at [presentNtp] shows. */
    fun nextStep(presentNtp: Long): Long = Math.floorDiv(presentNtp, STEP_MS) * STEP_MS + STEP_MS

    /**
     * ms from [nowNtp] until it is time to watch frames for [nextStep]:
     * frames rendered now reach the screen [latencyMs] later.
     */
    fun wakeDelay(nowNtp: Long, latencyMs: Long, nextStep: Long): Long =
        (nextStep - nowNtp - latencyMs - WAKE_EARLY_MS).coerceAtLeast(0)

    /**
     * The second of minute a frame presented at [presentNtp] is the first to
     * show — after the frame presented at [previousNtp] — or null (same
     * second, or shown too late to cue).
     */
    fun startedSecond(presentNtp: Long, previousNtp: Long): Int? {
        if (Math.floorDiv(presentNtp, 1000L) <= Math.floorDiv(previousNtp, 1000L)) return null
        if (Math.floorMod(presentNtp, 1000L) > MAX_CUE_LATE_MS) return null
        return SecondBoundary.secondOfMinute(presentNtp)
    }
}
