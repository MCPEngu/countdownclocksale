package com.mcpengu1.countdownclocksale.time

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import com.mcpengu1.countdownclocksale.time.CountdownCues.Cue

class CountdownCuesTest {

    @Test
    fun ticksThroughTheWindow_finalAtTheMinute() {
        assertEquals(Cue.FINAL, CountdownCues.cueFor(0, 3, true))
        assertEquals(Cue.TICK, CountdownCues.cueFor(57, 3, true))
        assertEquals(Cue.TICK, CountdownCues.cueFor(59, 3, true))
        assertEquals(Cue.NONE, CountdownCues.cueFor(56, 3, true))
        assertEquals(Cue.NONE, CountdownCues.cueFor(1, 3, true))
        assertEquals(Cue.NONE, CountdownCues.cueFor(30, 10, true))
    }

    @Test
    fun disabled_isSilent() {
        for (second in 0..59) assertEquals(Cue.NONE, CountdownCues.cueFor(second, 3, false))
    }

    @Test
    fun ticks_agreeWithTheCountdownWindow() {
        for (window in 1..10) {
            for (second in 0..59) {
                val cue = CountdownCues.cueFor(second, window, true)
                val inWindow = CountdownWindow.compute(second, 0, window).inWindow
                assertEquals("window=$window second=$second", inWindow, cue == Cue.TICK)
            }
            assertTrue(CountdownCues.cueFor(0, window, true) == Cue.FINAL)
        }
    }
}
