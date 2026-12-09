package com.mcpengu1.countdownclocksale.time

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FramePacingTest {

    /**
     * Frames every [frameMs] presented [latencyMs] after rendering; the
     * ticker logic as MainActivity runs it. Returns the drawn present times.
     */
    private fun simulate(startNtp: Long, endNtp: Long, frameMs: Double, latencyMs: Long): List<Long> {
        val drawn = mutableListOf<Long>()
        var nextStep = Long.MIN_VALUE
        var wakeAt = startNtp
        var vsync = 0
        while (true) {
            // First vsync at or after the wake-up.
            while (startNtp + vsync * frameMs < wakeAt) vsync++
            var now = (startNtp + vsync * frameMs).toLong()
            if (now > endNtp) return drawn
            while (!FramePacing.shouldDraw(now + latencyMs, nextStep)) {
                vsync++
                now = (startNtp + vsync * frameMs).toLong()
            }
            val present = now + latencyMs
            drawn += present
            nextStep = FramePacing.nextStep(present)
            wakeAt = now + FramePacing.wakeDelay(now, latencyMs, nextStep)
            vsync++
        }
    }

    @Test
    fun everySecondShows_onTheFirstFramePresentedAfterIt_neverEarly() {
        for (frameMs in listOf(1000 / 120.0, 1000 / 60.0, 1000 / 30.0)) {
            for (latency in listOf(0L, 17L, 33L, 50L)) {
                val drawn = simulate(10_003, 20_000, frameMs, latency)
                for (second in 11L..19L) {
                    val boundary = second * 1000
                    val first = drawn.first { it >= boundary }
                    assertTrue("frame=$frameMs latency=$latency second=$second first=$first",
                        first - boundary <= frameMs + 1)
                }
                // Each 50 ms step is drawn at most a frame late.
                for (i in 1 until drawn.size) {
                    assertTrue(drawn[i] > drawn[i - 1])
                    assertTrue("gap ${drawn[i] - drawn[i - 1]}", drawn[i] - drawn[i - 1] <= FramePacing.STEP_MS + frameMs + 1)
                }
            }
        }
    }

    @Test
    fun shouldDraw_waitsForTheStep() {
        assertFalse(FramePacing.shouldDraw(59_999, 60_000))
        assertTrue(FramePacing.shouldDraw(60_000, 60_000))
        assertTrue(FramePacing.shouldDraw(5, Long.MIN_VALUE))
    }

    @Test
    fun nextStep_isTheFollowing50ms() {
        assertEquals(60_050L, FramePacing.nextStep(60_000))
        assertEquals(60_050L, FramePacing.nextStep(60_049))
        assertEquals(0L, FramePacing.nextStep(-1))
    }

    @Test
    fun wakeDelay_leavesRoomForTheLatency() {
        assertEquals(50L - 20 - 20, FramePacing.wakeDelay(60_000, 20, 60_050))
        assertEquals(0L, FramePacing.wakeDelay(60_040, 20, 60_050))
    }

    @Test
    fun startedSecond_onlyForTheFirstFrameOfASecond_andNotLate() {
        assertEquals(0, FramePacing.startedSecond(60_004, 59_996))
        assertNull(FramePacing.startedSecond(60_054, 60_004))
        assertNull("too late to cue", FramePacing.startedSecond(60_200, 59_950))
        assertEquals(1, FramePacing.startedSecond(61_000, 60_950))
    }

    @Test
    fun critical_isTheWindowAndTheStartOfTheMinute() {
        assertFalse(FramePacing.isCritical(55, 999, 3))
        assertTrue("a second before the window: the rate switch lands there", FramePacing.isCritical(56, 0, 3))
        assertTrue(FramePacing.isCritical(57, 0, 3))
        assertTrue(FramePacing.isCritical(59, 999, 3))
        assertTrue(FramePacing.isCritical(0, 299, 3))
        assertFalse(FramePacing.isCritical(0, 300, 3))
        assertTrue("window 0 still covers the last second", FramePacing.isCritical(58, 0, 0))
        assertFalse(FramePacing.isCritical(57, 999, 0))
        assertTrue(FramePacing.isCritical(49, 0, 10))
        assertFalse(FramePacing.isCritical(48, 999, 10))
    }
}
