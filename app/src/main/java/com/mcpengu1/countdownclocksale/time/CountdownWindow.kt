package com.mcpengu1.countdownclocksale.time

/**
 * Pure countdown-window math, kept free of Android types so it is unit-tested.
 *
 * The window is the last [window] seconds of every minute (57..59 for 3s).
 */
object CountdownWindow {

    data class State(
        val inWindow: Boolean,
        /** 0 at the window start → 1 at the minute end; 0 outside the window. */
        val fraction: Float,
    )

    fun compute(
        second: Int,
        millis: Int,
        window: Int,
        enabled: Boolean = true,
    ): State {
        if (!enabled || window <= 0) return State(false, 0f)
        val elapsed = second - (60 - window)
        if (elapsed < 0) return State(false, 0f)
        return State(true, ((elapsed + millis / 1000f) / window).coerceIn(0f, 1f))
    }
}
