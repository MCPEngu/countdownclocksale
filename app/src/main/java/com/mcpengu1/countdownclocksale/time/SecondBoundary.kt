package com.mcpengu1.countdownclocksale.time

/** Whole-second math on the NTP-corrected clock. */
object SecondBoundary {

    /**
     * Second of minute (0..59) of [epochMillis]. Plain epoch math instead of
     * the device zone (renderClock()'s Calendar): every zone in use today is
     * offset by whole minutes, so the seconds agree.
     */
    fun secondOfMinute(epochMillis: Long): Int =
        Math.floorMod(Math.floorDiv(epochMillis, 1000L), 60L).toInt()
}
