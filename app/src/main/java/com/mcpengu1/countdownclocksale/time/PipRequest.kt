package com.mcpengu1.countdownclocksale.time

import android.os.SystemClock

/**
 * A pending "go straight into PiP" request, shared across the process —
 * the Quick Settings tile sets it just before launching MainActivity
 * (same process) and the activity consumes it when it next shows. Uptime
 * based: a request must not outlive the device going to sleep.
 */
object PipRequest {

    /** Stale after this long — a later normal launch must not PiP. */
    const val TTL_MS = 5_000L

    @Volatile
    private var requestedAtUptime: Long = -1L

    /** Call right before the tile launches MainActivity. */
    fun request() {
        requestedAtUptime = SystemClock.uptimeMillis()
    }

    /**
     * Whether a request is alive at [nowUptime] (default: now). MainActivity
     * calls this with defaults when it shows up.
     */
    fun isFresh(unsetAt: Long = requestedAtUptime, nowUptime: Long = SystemClock.uptimeMillis()) =
        unsetAt >= 0 && nowUptime - unsetAt < TTL_MS

    /**
     * Consumes a fresh request (single-shot) — call when MainActivity gains
     * focus, not only on create: the tile's launcher intent most often
     * brings an existing task forward, where no new instance is made.
     */
    fun consumeIfFresh(unsetAt: Long = requestedAtUptime, nowUptime: Long = SystemClock.uptimeMillis()): Boolean {
        if (!isFresh(unsetAt, nowUptime)) return false
        clear()
        return true
    }

    /** A request is only ever consumed once: MainActivity clears it on show. */
    fun clear() {
        requestedAtUptime = -1L
    }
}
