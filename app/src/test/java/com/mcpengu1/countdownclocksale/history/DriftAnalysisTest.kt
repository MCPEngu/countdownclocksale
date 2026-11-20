package com.mcpengu1.countdownclocksale.history

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.random.Random

class DriftAnalysisTest {

    private val t0 = 1_793_000_000_000L
    private val minute = 60_000L

    private fun sample(
        wall: Long,
        offset: Long,
        errorBound: Long = 10,
        delay: Long = 20,
        server: String = "time.cloudflare.com",
    ) = SyncSample(wall, offset, errorBound, delay, server)

    /** One sync a minute, offset = start + rate·t (+ noise up to ±[noise] ms). */
    private fun linear(
        count: Int,
        msPerHour: Double,
        start: Long = 300,
        from: Long = t0,
        noise: Int = 0,
        seed: Int = 1,
    ): List<SyncSample> {
        val random = Random(seed)
        return (0 until count).map { i ->
            val wall = from + i * minute
            val drift = msPerHour * (wall - from) / 3_600_000.0
            val jitter = if (noise == 0) 0 else random.nextInt(-noise, noise + 1)
            sample(wall, start + Math.round(drift) + jitter)
        }
    }

    @Test
    fun linearDriftWithNoise_slopeWithin5Percent() {
        val samples = linear(count = 180, msPerHour = 40.0, noise = 4)
        val summary = DriftAnalysis.summarize(samples)
        assertEquals(1, summary.segments.size)
        assertEquals(40.0, summary.driftMsPerHour!!, 40.0 * 0.05)
    }

    @Test
    fun negativeDrift() {
        val rate = DriftAnalysis.driftMsPerHour(linear(count = 120, msPerHour = -12.0))!!
        assertEquals(-12.0, rate, 0.6)
    }

    @Test
    fun weights_favorPreciseSyncs() {
        val precise = linear(count = 60, msPerHour = 10.0)
        // A sloppy outlier (huge error bound) barely moves the slope.
        val sloppy = precise + sample(precise.last().wallMillis + minute, offset = 900, errorBound = 2_000)
        val rate = DriftAnalysis.driftMsPerHour(sloppy)!!
        assertEquals(10.0, rate, 0.5)
    }

    @Test
    fun stepJump_makesTwoSegments_andDriftUsesTheLatest() {
        val before = linear(count = 40, msPerHour = 100.0, start = 0)
        val after = linear(count = 40, msPerHour = 20.0, start = -2_000, from = t0 + 40 * minute)
        val summary = DriftAnalysis.summarize(before + after)
        assertEquals(listOf(before, after), summary.segments)
        assertEquals(20.0, summary.driftMsPerHour!!, 1.0)
        assertEquals(after.last().offsetMs, summary.latestOffsetMs)
    }

    @Test
    fun breakMarker_splitsEvenWithoutAJump() {
        val a = linear(count = 5, msPerHour = 0.0)
        val b = linear(count = 5, msPerHour = 0.0, from = t0 + 10 * minute)
        val segments = DriftAnalysis.segments(a + SyncSample.breakAt(t0 + 6 * minute) + b)
        assertEquals(listOf(a, b), segments)
    }

    @Test
    fun longGap_splits() {
        val a = sample(t0, 10)
        val b = sample(t0 + DriftAnalysis.MAX_GAP_MS + 1, 10)
        assertEquals(2, DriftAnalysis.segments(listOf(a, b)).size)
    }

    @Test
    fun smallChange_withinErrorBounds_doesNotSplit() {
        val a = sample(t0, 10, errorBound = 40)
        // 120 ms apart: over MIN_STEP_MS, but within 50 + 40 + 40.
        val b = sample(t0 + minute, 130, errorBound = 40)
        assertEquals(1, DriftAnalysis.segments(listOf(a, b)).size)
        val c = sample(t0 + 2 * minute, 300, errorBound = 40)
        assertEquals(2, DriftAnalysis.segments(listOf(a, b, c)).size)
    }

    @Test
    fun tooFewSamples_orTooShort_noDrift() {
        assertNull(DriftAnalysis.driftMsPerHour(linear(count = DriftAnalysis.MIN_SAMPLES - 1, msPerHour = 50.0)))
        // Enough syncs, but only 9 minutes.
        assertNull(DriftAnalysis.driftMsPerHour(linear(count = 10, msPerHour = 50.0)))
        assertNotNull(DriftAnalysis.driftMsPerHour(linear(count = 31, msPerHour = 50.0)))
    }

    @Test
    fun summary_statsAndServers() {
        val samples = listOf(
            sample(t0, 100, errorBound = 10, delay = 20, server = "a"),
            sample(t0 + minute, 101, errorBound = 20, delay = 40, server = "b"),
            sample(t0 + 2 * minute, 102, errorBound = 30, delay = 30, server = "b"),
            sample(t0 + 3 * minute, 103, errorBound = 40, delay = 10, server = "b"),
        )
        val summary = DriftAnalysis.summarize(samples)
        assertEquals(4, summary.count)
        assertEquals(3 * minute, summary.spanMs)
        assertEquals(25.0, summary.meanErrorBoundMs!!, 0.0)
        assertEquals(103L, summary.latestOffsetMs)
        assertNull(summary.driftMsPerHour)
        assertEquals(
            listOf(DriftAnalysis.ServerStat("b", 30, 3), DriftAnalysis.ServerStat("a", 20, 1)),
            summary.servers
        )
    }

    @Test
    fun summary_empty() {
        val summary = DriftAnalysis.summarize(listOf(SyncSample.breakAt(t0)))
        assertEquals(0, summary.count)
        assertEquals(emptyList<List<SyncSample>>(), summary.segments)
        assertNull(summary.latestOffsetMs)
        assertNull(summary.meanErrorBoundMs)
        assertNull(summary.driftMsPerHour)
    }

    @Test
    fun median_isLowerMiddle() {
        assertEquals(2L, DriftAnalysis.median(listOf(3, 1, 2)))
        assertEquals(2L, DriftAnalysis.median(listOf(4, 1, 3, 2)))
        assertEquals(5L, DriftAnalysis.median(listOf(5)))
    }

    @Test
    fun trailingBreak_clearsCurrentDrift_untilNewEpochAccumulates() {
        val before = linear(count = 40, msPerHour = 30.0)
        val summary = DriftAnalysis.summarize(before + SyncSample.breakAt(before.last().wallMillis + 1_000))
        assertEquals(40, summary.count)
        assertEquals(before.last().offsetMs, summary.latestOffsetMs)
        assertNull(summary.driftMsPerHour)
    }

    @Test
    fun chartSlice_idleOvernightGap_doesNotEmitFalseBreakLine() {
        val night = sample(t0, 12)
        val morning = sample(t0 + DriftAnalysis.MAX_GAP_MS + 60_000L, 18)
        val slice = DriftAnalysis.chartSlice(listOf(night, morning), rangeMs = null, nowMillis = morning.wallMillis)
        assertEquals(2, slice.segments.size)
        assertEquals(emptyList<Long>(), slice.breakMillis)
    }

    @Test
    fun chartSlice_preservesExactBreakInRange_evenWhenPreBreakSyncsAreOlder() {
        val old = sample(t0 - 2 * 3_600_000L, 10)
        val breakAt = t0 - 1_800_000L
        val recent = sample(t0 - 1_740_000L, -3_000)
        val slice = DriftAnalysis.chartSlice(
            listOf(old, SyncSample.breakAt(breakAt), recent),
            rangeMs = 3_600_000L,
            nowMillis = t0,
        )
        assertEquals(1, slice.inRangeCount)
        assertEquals(listOf(listOf(recent)), slice.segments)
        assertEquals(listOf(breakAt), slice.breakMillis)
    }

    @Test
    fun chartSlice_keepsLeftAnchorWithinGap_andExcludesDistantOnes() {
        val justBefore = sample(t0 - 3_600_000L - 20_000L, 50)
        val firstInside = sample(t0 - 3_600_000L + 40_000L, 52)
        val slice = DriftAnalysis.chartSlice(
            listOf(justBefore, firstInside),
            rangeMs = 3_600_000L,
            nowMillis = t0,
        )
        assertEquals(1, slice.inRangeCount)
        assertEquals(listOf(listOf(justBefore, firstInside)), slice.segments)

        // Far older than gapMs: no misleading line across an unmeasured gap.
        val farBefore = sample(t0 - 3_600_000L - DriftAnalysis.DEFAULT_CHART_GAP_MS - 60_000L, 50)
        val gapped = DriftAnalysis.chartSlice(
            listOf(farBefore, firstInside),
            rangeMs = 3_600_000L,
            nowMillis = t0,
        )
        assertEquals(1, gapped.inRangeCount)
        assertEquals(listOf(listOf(firstInside)), gapped.segments)
    }

    @Test
    fun chartSlice_neverDropsSampleSlightlyAheadOfNow_andPadsSingleSyncAllSpan() {
        val futureByJitter = sample(t0 + 25L, 15)
        val slice = DriftAnalysis.chartSlice(
            listOf(futureByJitter),
            rangeMs = null,
            nowMillis = t0,
        )
        assertEquals(1, slice.inRangeCount)
        assertEquals(t0 + 25L, slice.toMillis)
        assertEquals(DriftAnalysis.MIN_ALL_SPAN_MS, slice.toMillis - slice.fromMillis)
    }
}
