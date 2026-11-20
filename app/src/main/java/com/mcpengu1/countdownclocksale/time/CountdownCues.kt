package com.mcpengu1.countdownclocksale.time

/**
 * What happens when a second starts: a tick through the countdown window,
 * the final cue at :00 (the sale moment). Same window as [CountdownWindow].
 */
object CountdownCues {

    enum class Cue { NONE, TICK, FINAL }

    fun cueFor(secondOfMinute: Int, window: Int, enabled: Boolean): Cue = when {
        !enabled || window <= 0 -> Cue.NONE
        secondOfMinute == 0 -> Cue.FINAL
        secondOfMinute >= 60 - window -> Cue.TICK
        else -> Cue.NONE
    }
}
