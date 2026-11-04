package vn.timing.saleclock.history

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
        /** Of the latest segment; null when it is too short. */
        val driftMsPerHour: Double?,
        /** Most used first. */
        val servers: List<ServerStat>,
    )

    /**
     * Splits [samples] (in recorded order) wherever the system clock was
     * stepped: a break marker, an offset jump the drift and both syncs'
     * error bounds can't explain, or a gap over [MAX_GAP_MS].
     */
    fun segments(samples: List<SyncSample>): List<List<SyncSample>> {
        val result = mutableListOf<MutableList<SyncSample>>()
        var current = mutableListOf<SyncSample>()
        var broken = false
        for (s in samples) {
            if (s.isBreak) {
                broken = true
                continue
            }
            val prev = current.lastOrNull()
            if (prev != null && (broken || isStep(prev, s))) {
                result.add(current)
                current = mutableListOf()
            }
            broken = false
            current.add(s)
        }
        if (current.isNotEmpty()) result.add(current)
        return result
    }

    private fun isStep(a: SyncSample, b: SyncSample): Boolean {
        val gap = abs(b.wallMillis - a.wallMillis)
        if (gap > MAX_GAP_MS) return true
        val drift = STEP_DRIFT_FACTOR * DRIFT_PPM * gap / 1_000_000
        val allowed = max(MIN_STEP_MS, drift) + a.errorBoundMs + b.errorBoundMs
        return abs(b.offsetMs - a.offsetMs) > allowed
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
        val segments = segments(samples)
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
            driftMsPerHour = segments.lastOrNull()?.let(::driftMsPerHour),
            servers = servers,
        )
    }

    /** Lower median of a non-empty list. */
    internal fun median(values: List<Long>): Long {
        val sorted = values.sorted()
        return sorted[(sorted.size - 1) / 2]
    }
}
