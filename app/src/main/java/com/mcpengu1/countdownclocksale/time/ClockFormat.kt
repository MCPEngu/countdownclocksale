package com.mcpengu1.countdownclocksale.time

/**
 * Display precision of the clock, cycled by tapping it:
 * seconds `18:15:39` → tenths `18:15:46.9` → milliseconds `18:15:55.731`.
 * Stored as the number of fractional digits (0, 1 or 3).
 */
object ClockFormat {

    const val SECONDS = 0
    const val TENTHS = 1
    const val MILLIS = 3

    private val cycle = intArrayOf(SECONDS, TENTHS, MILLIS)

    /** Any stored value outside the cycle falls back to milliseconds. */
    fun sanitize(digits: Int): Int = if (digits in cycle) digits else MILLIS

    fun next(digits: Int): Int = cycle[(cycle.indexOf(sanitize(digits)) + 1) % cycle.size]

    /**
     * Fractional part for [millis] (0..999) with [digits] digits, truncated —
     * a clock must never show a tenth that has not started yet.
     */
    fun fraction(millis: Int, digits: Int): String = when (sanitize(digits)) {
        SECONDS -> ""
        TENTHS -> (millis / 100).toString()
        else -> millis.toString().padStart(3, '0')
    }
}
