package com.mcpengu1.countdownclocksale.time

import org.junit.Assert.assertEquals
import org.junit.Test

class ClockFormatTest {

    @Test
    fun tapCyclesSecondsTenthsMillis() {
        assertEquals(ClockFormat.TENTHS, ClockFormat.next(ClockFormat.SECONDS))
        assertEquals(ClockFormat.MILLIS, ClockFormat.next(ClockFormat.TENTHS))
        assertEquals(ClockFormat.SECONDS, ClockFormat.next(ClockFormat.MILLIS))
        // Garbage is treated as millis, so the next tap lands on seconds.
        assertEquals(ClockFormat.SECONDS, ClockFormat.next(2))
    }

    @Test
    fun fraction_matchesReferenceFormats() {
        assertEquals("", ClockFormat.fraction(731, ClockFormat.SECONDS))
        assertEquals("9", ClockFormat.fraction(960, ClockFormat.TENTHS))
        assertEquals("731", ClockFormat.fraction(731, ClockFormat.MILLIS))
    }

    @Test
    fun fraction_truncatesAndPads() {
        // Never round up: .999 is still tenth 9, not "10".
        assertEquals("9", ClockFormat.fraction(999, ClockFormat.TENTHS))
        assertEquals("0", ClockFormat.fraction(99, ClockFormat.TENTHS))
        assertEquals("000", ClockFormat.fraction(0, ClockFormat.MILLIS))
        assertEquals("007", ClockFormat.fraction(7, ClockFormat.MILLIS))
        assertEquals("050", ClockFormat.fraction(50, ClockFormat.MILLIS))
        for (millis in 0..999) {
            assertEquals(1, ClockFormat.fraction(millis, ClockFormat.TENTHS).length)
            assertEquals(3, ClockFormat.fraction(millis, ClockFormat.MILLIS).length)
        }
    }
}
