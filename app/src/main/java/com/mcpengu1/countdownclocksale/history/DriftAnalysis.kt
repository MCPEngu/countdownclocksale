package com.mcpengu1.countdownclocksale.history

import com.mcpengu1.countdownclocksale.time.TimeRepository
import kotlin.math.abs
import kotlin.math.max

/**
 * What the sync history says about the phone's own clock. Pure.
 *
 * Android steps the system clock itself (network time, NITZ, the user), so
 * the offset history is split into segments at every step; the drift rate
 * only looks at the latest segment.
 */
object DriftAnalysis {

    /** Any offset change bigger than this between two syncs is a step… */
    const val MIN_STEP_MS = 50L

    /**
     * …or bigger than this many times what a free-running clock drifts
     * ([DRIFT_PPM]) over the gap: a long gap allows more drift.
     */
    const val STEP_DRIFT_FACTOR = 20

    /** A loose quartz drift rate, in parts per million (≈ 36 ms/hour). */
    const val DRIFT_PPM = 10

    /** Syncs further apart than this never share a segment. */
    const val MAX_GAP_MS = 6L * 60 * 60 * 1000

    /** Minimum time axis span in the "All" view so 1–2 syncs have distinct tick labels. */
    const val MIN_ALL_SPAN_MS = 60_000L

    /** Five missed resyncs: the clock wasn't open in between. */
    const val DEFAULT_CHART_GAP_MS = 5 * TimeRepository.RESYNC_INTERVAL_MS

    /** The drift rate needs this many syncs spanning [MIN_SPAN_MS]. */
    const val MIN_SAMPLES = 10
    const val MIN_SPAN_MS = 30L * 60 * 1000

    private const val HOUR_MS = 3_600_000.0

    data class ServerStat(val server: String, val medianDelayMs: Long, val count: Int)

    data class Summary(
        /** Syncs, oldest first, split at clock steps; no break markers. */
        val segments: List<List<SyncSample>>,
        val count: Int,
        /** First to last sync. */
        val spanMs: Long,
        val latestOffsetMs: Long?,
        val meanErrorBoundMs: Double?,
        /** Of the latest segment; null when it is too short or followed by a clock step. */
        val driftMsPerHour: Double?,
        /** Most used first. */
        val servers: List<ServerStat>,
    )

    data class ChartSlice(
        /** Segments visible in (plus at most one left-edge anchor into) [fromMillis]..[toMillis]. */
        val segments: List<List<SyncSample>>,
        /** Number of sync samples inside [fromMillis]..[toMillis]. */
        val inRangeCount: Int,
        /** Exact wallMillis of clock-step breaks inside [fromMillis]..[toMillis]. */
        val breakMillis: List<Long>,
        val fromMillis: Long,
        val toMillis: Long,
    ) {
        val isEmpty: Boolean get() = inRangeCount == 0
    }

    private data class Partitioned(
        val segments: List<List<SyncSample>>,
        val breaks: List<Long>,
        val trailingBreak: Boolean,
    )

    /**
     * Splits [samples] (in recorded order) wherever the system clock was
     * stepped: a break marker, an offset jump the drift and both syncs'
     * error bounds can't explain, or a gap over [MAX_GAP_MS].
     */
    fun segments(samples: List<SyncSample>): List<List<SyncSample>> = partition(samples).segments

    private fun partition(samples: List<SyncSample>): Partitioned {
        val segments = mutableListOf<MutableList<SyncSample>>()
        val breaks = mutableListOf<Long>()
        var current = mutableListOf<SyncSample>()
        var pendingBreakAt: Long? = null
        var seenSync = false

        for (s in samples) {
            if (s.isBreak) {
                if (seenSync) pendingBreakAt = s.wallMillis
                continue
            }
            seenSync = true
            val prev = current.lastOrNull()
            if (prev != null) {
                val breakWall = pendingBreakAt
                val explicitBreak = breakWall != null
                val jump = isOffsetJump(prev, s)
                val idleSplit = abs(s.wallMillis - prev.wallMillis) > MAX_GAP_MS
                if (explicitBreak || jump || idleSplit) {
                    segments.add(current)
                    current = mutableListOf()
                    when {
                        breakWall != null -> breaks.add(breakWall)
                        jump -> breaks.add((prev.wallMillis + s.wallMillis) / 2)
                    }
                }
            }
            pendingBreakAt = null
            current.add(s)
        }
        if (current.isNotEmpty()) segments.add(current)
        val trailingBreakAt = pendingBreakAt
        if (trailingBreakAt != null) breaks.add(trailingBreakAt)
        return Partitioned(segments, breaks, trailingBreakAt != null)
    }

    private fun isOffsetJump(a: SyncSample, b: SyncSample): Boolean {
        val gap = abs(b.wallMillis - a.wallMillis)
        val drift = STEP_DRIFT_FACTOR * DRIFT_PPM * gap / 1_000_000
        val allowed = max(MIN_STEP_MS, drift) + a.errorBoundMs + b.errorBoundMs
        return abs(b.offsetMs - a.offsetMs) > allowed
    }

    /**
     * Slices [samples] for the chart over the last [rangeMs] (or all history
     * when `null`), preserving exact `#break` timestamps inside the window and
     * keeping one immediately preceding same-segment sample so lines connect
     * cleanly to the left border instead of starting mid-air.
     */
    fun chartSlice(
        samples: List<SyncSample>,
        rangeMs: Long?,
        nowMillis: Long,
        gapMs: Long = DEFAULT_CHART_GAP_MS,
    ): ChartSlice {
        val partitioned = partition(samples)
        val syncs = partitioned.segments.flatten()
        val latest = maxOf(
            nowMillis,
            syncs.maxOfOrNull { it.wallMillis } ?: Long.MIN_VALUE,
            partitioned.breaks.maxOrNull() ?: Long.MIN_VALUE,
        )
        val to = latest
        val from = if (rangeMs != null) {
            to - rangeMs
        } else {
            if (syncs.isEmpty()) {
                return ChartSlice(emptyList(), 0, emptyList(), to - MIN_ALL_SPAN_MS, to)
            }
            val earliest = minOf(
                syncs.first().wallMillis,
                partitioned.breaks.minOrNull() ?: Long.MAX_VALUE,
            )
            if (to - earliest < MIN_ALL_SPAN_MS) to - MIN_ALL_SPAN_MS else earliest
        }

        val inRangeCount = syncs.count { it.wallMillis in from..to }
        if (inRangeCount == 0) {
            return ChartSlice(emptyList(), 0, emptyList(), from, to)
        }

        val sliced = buildList {
            for (segment in partitioned.segments) {
                val inside = segment.filter { it.wallMillis in from..to }
                if (inside.isEmpty()) continue
                val anchor = segment.lastOrNull { it.wallMillis < from }
                    ?.takeIf { inside.first().wallMillis - it.wallMillis <= gapMs }
                add(if (anchor != null) listOf(anchor) + inside else inside)
            }
        }
        val visibleBreaks = partitioned.breaks.filter { it in from..to }
        return ChartSlice(sliced, inRangeCount, visibleBreaks, from, to)
    }

    /**
     * Weighted least-squares slope of offset over time, in ms per hour:
     * positive = the offset grows = the phone's clock falls further behind.
     * Weights 1/errorBound², so a slow, sloppy sync barely counts. null
     * with fewer than [MIN_SAMPLES] syncs or a span under [MIN_SPAN_MS].
     */
    fun driftMsPerHour(segment: List<SyncSample>): Double? {
        if (segment.size < MIN_SAMPLES) return null
        val t0 = segment.first().wallMillis
        if (segment.last().wallMillis - t0 < MIN_SPAN_MS) return null
        var sw = 0.0
        var sx = 0.0
        var sy = 0.0
        for (s in segment) {
            val w = weight(s)
            sw += w
            sx += w * (s.wallMillis - t0)
            sy += w * s.offsetMs
        }
        val mx = sx / sw
        val my = sy / sw
        var sxx = 0.0
        var sxy = 0.0
        for (s in segment) {
            val w = weight(s)
            val dx = (s.wallMillis - t0) - mx
            sxx += w * dx * dx
            sxy += w * dx * (s.offsetMs - my)
        }
        if (sxx == 0.0) return null
        return sxy / sxx * HOUR_MS
    }

    private fun weight(s: SyncSample): Double {
        val e = max(1L, s.errorBoundMs).toDouble()
        return 1.0 / (e * e)
    }

    fun summarize(samples: List<SyncSample>): Summary {
        val partitioned = partition(samples)
        val segments = partitioned.segments
        val syncs = segments.flatten()
        val servers = syncs.groupBy { it.server }
            .map { (server, list) -> ServerStat(server, median(list.map { it.delayMs }), list.size) }
            .sortedWith(compareByDescending<ServerStat> { it.count }.thenBy { it.server })
        return Summary(
            segments = segments,
            count = syncs.size,
            spanMs = if (syncs.isEmpty()) 0 else syncs.last().wallMillis - syncs.first().wallMillis,
            latestOffsetMs = syncs.lastOrNull()?.offsetMs,
            meanErrorBoundMs = syncs.takeIf { it.isNotEmpty() }?.map { it.errorBoundMs }?.average(),
            driftMsPerHour = if (partitioned.trailingBreak) null else segments.lastOrNull()?.let(::driftMsPerHour),
            servers = servers,
        )
    }

    /** Lower median of a non-empty list. */
    internal fun median(values: List<Long>): Long {
        val sorted = values.sorted()
        return sorted[(sorted.size - 1) / 2]
    }
}
