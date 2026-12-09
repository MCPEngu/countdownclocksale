package com.mcpengu1.countdownclocksale.time

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CountdownWindowTest {

    private fun secondsInWindow(window: Int): List<Int> =
        (0..59).filter { CountdownWindow.compute(it, 0, window).inWindow }

    @Test
    fun windowIsLastSecondsOfMinute() {
        assertEquals(listOf(57, 58, 59), secondsInWindow(3))
        assertEquals(listOf(59), secondsInWindow(1))
        assertEquals((50..59).toList(), secondsInWindow(10))
        for (window in 1..10) {
            assertEquals((60 - window..59).toList(), secondsInWindow(window))
        }
    }

    @Test
    fun fraction_sweepsFromZeroToOneAcrossTheWindow() {
        assertEquals(0f, CountdownWindow.compute(57, 0, 3).fraction, 1e-6f)
        assertEquals(0.5f, CountdownWindow.compute(58, 500, 3).fraction, 1e-6f)
        assertEquals(0.99967f, CountdownWindow.compute(59, 999, 3).fraction, 1e-4f)
    }

    @Test
    fun fraction_isMonotonicInsideWindow() {
        var previous = -1f
        for (step in 0 until 5 * 20) {
            val state = CountdownWindow.compute(55 + step / 20, (step % 20) * 50, 5)
            assertTrue("step=$step", state.inWindow)
            assertTrue("step=$step", state.fraction > previous)
            previous = state.fraction
        }
    }

    @Test
    fun outsideWindowOrDisabled_isIdle() {
        val outside = CountdownWindow.compute(10, 500, 3)
        assertFalse(outside.inWindow)
        assertEquals(0f, outside.fraction, 0f)
        // :00 is the "0" mark — the window has just ended.
        assertFalse(CountdownWindow.compute(0, 0, 3).inWindow)
        assertFalse(CountdownWindow.compute(56, 999, 3).inWindow)
        assertFalse(CountdownWindow.compute(58, 0, 3, enabled = false).inWindow)
    }
}
