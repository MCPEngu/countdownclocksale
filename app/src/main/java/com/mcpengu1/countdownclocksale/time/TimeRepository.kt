package com.mcpengu1.countdownclocksale.time

import java.util.concurrent.CopyOnWriteArrayList

/**
 * Holds the wall clock used everywhere in the app.
 *
 * timeSource: "ntp" (default) → system clock plus the offset measured at the
 * last successful sync, so per-tick reads are pure arithmetic (no network on
 * the clock path); "system" → System.currentTimeMillis() as-is.
 *
 * preferredServer: null = auto (min-delay among all servers each sync),
 * or a host (built-in or the user's custom one) to pin the sync target.
 * customServer: user-entered host; also joins the auto candidates.
 */
object TimeRepository {

    const val SOURCE_NTP = "ntp"
    const val SOURCE_SYSTEM = "system"

    /** Periodic resync while the clock is on screen (MainActivity). */
    const val RESYNC_INTERVAL_MS = 60_000L

    /**
     * Default NTP second of every minute the periodic resync lands on: a
     * fresh offset just before the countdown window (at most 10 s, so from
     * :50 on) and the :00 that matters, with room for one server timeout
     * before the window opens — a new offset mid-countdown makes it jump.
     */
    const val DEFAULT_RESYNC_SECOND = 40

    /** A sync can take this long: one server timing out (NtpClient, 5 s). */
    const val RESYNC_MARGIN_SECONDS = 5

    /** Second of the minute (0..59) periodic resyncs land on; user setting. */
    @Volatile
    var resyncSecond: Int = DEFAULT_RESYNC_SECOND
        set(value) {
            field = value.coerceIn(0, 59)
        }

    /** Closest two periodic syncs may be (startup sync just before :40). */
    const val MIN_RESYNC_GAP_MS = RESYNC_INTERVAL_MS / 2

    var timeSource: String = SOURCE_NTP
        set(value) {
            field = value
            listeners.forEach { it() }
        }

    @Volatile
    var lastSyncResult: SyncState = SyncState.Idle
        private set

    var lastSyncServer: String? = null
        private set

    var preferredServer: String? = null
        private set

    var customServer: String? = null
        private set

    /** Servers tried in auto mode and measured by [benchmarkBlocking]. */
    val candidates: List<String>
        get() = (NtpClient.servers + listOfNotNull(customServer)).distinct()

    /** ntpEpoch - deviceEpoch at the moment of the sync. */
    @Volatile
    private var offsetMillis: Long = 0L
    private var hasOffset = false

    /** Monotonic time of the last sync attempt; null = never synced. */
    @Volatile
    private var lastSyncAttemptNanos: Long? = null

    /**
     * Monotonic time of the last successful sync (null = none yet): a system
     * clock change can't make its age negative.
     */
    @Volatile
    var lastSuccessNanos: Long? = null
        private set

    /** NTP-corrected wall time recorded at [lastSuccessNanos]. */
    @Volatile
    private var lastSuccessWallMillis: Long? = null

    /** Error bound (±ms) of the offset in use, from the last successful sync. */
    @Volatile
    var lastSuccessErrorBound: Long? = null
        private set

    /**
     * Each successful [syncNowBlocking] result with its NTP-corrected wall
     * time, on the sync thread (the sync history records it). Benchmarks
     * aren't reported.
     */
    @Volatile
    var onSample: ((NtpClient.Result, Long) -> Unit)? = null

    private val syncLock = Any()
    // Notified from the sync worker thread while the UI adds/removes.
    private val listeners = CopyOnWriteArrayList<() -> Unit>()

    /** NTP query used by [syncNowBlocking]; swapped out in unit tests. */
    internal var query: (List<String>) -> NtpClient.Result? = NtpClient::queryBest

    /** System clock used by [nowMillis]; swapped out in unit tests. */
    internal var systemClock: () -> Long = System::currentTimeMillis

    /** Monotonic clock for resync scheduling; swapped out in unit tests. */
    internal var monotonicNanos: () -> Long = System::nanoTime

    sealed interface SyncState {
        data object Idle : SyncState
        data object Syncing : SyncState
        data class Synced(val offset: Long, val errorBound: Long) : SyncState
        /** @param keptOffset an earlier sync's offset is still applied. */
        data class Failed(val keptOffset: Boolean) : SyncState
    }

    /** @param server a host to pin, or null for auto. */
    fun setPreferredServer(server: String?) {
        preferredServer = server
        listeners.forEach { it() }
    }

    /** @param server the user's custom host, or null when none is set. */
    fun setCustomServer(server: String?) {
        customServer = server
        listeners.forEach { it() }
    }

    fun addListener(listener: () -> Unit) {
        listeners.add(listener)
    }

    fun removeListener(listener: () -> Unit) {
        listeners.remove(listener)
    }

    val isNtp: Boolean get() = timeSource == SOURCE_NTP

    fun nowMillis(): Long = when (timeSource) {
        SOURCE_NTP -> systemClock() + offsetMillis
        else -> systemClock()
    }

    /** Blocking sync; call from a background thread. */
    fun syncNowBlocking(): SyncState {
        val (resultState, sample) = synchronized(syncLock) {
            lastSyncAttemptNanos = monotonicNanos()
            lastSyncResult = SyncState.Syncing
            listeners.forEach { it() }
            val best = query(preferredServer?.let(::listOf) ?: candidates)
            val s: Pair<NtpClient.Result, Long>? = if (best == null) {
                // Keep the previous offset: a transient network blip mid-sale must
                // not make the clock jump back to the drifting system time.
                lastSyncResult = SyncState.Failed(keptOffset = hasOffset)
                null
            } else {
                hasOffset = true
                offsetMillis = best.offsetMillis
                lastSyncServer = best.server
                lastSuccessNanos = monotonicNanos()
                lastSuccessErrorBound = best.errorBoundMillis
                lastSyncResult = SyncState.Synced(best.offsetMillis, best.errorBoundMillis)
                val wall = systemClock() + best.offsetMillis
                lastSuccessWallMillis = wall
                best to wall
            }
            lastSyncResult to s
        }
        // Outside the lock: the recorder does file I/O (sync history); a
        // queued sync shouldn't block on it. Run before notifying listeners so
        // SyncHistoryActivity reloads with the new sample already on disk.
        sample?.let { onSample?.invoke(it.first, it.second) }
        listeners.forEach { it() }
        return resultState
    }

    /**
     * True wall-clock estimate immune to sudden system-clock steps: advances
     * from the last successful NTP sync via [monotonicNanos], falling back to
     * [nowMillis] before any sync has succeeded.
     */
    fun estimatedWallMillis(): Long {
        val wall = lastSuccessWallMillis
        val nanos = lastSuccessNanos
        return if (wall != null && nanos != null) {
            wall + (monotonicNanos() - nanos) / 1_000_000
        } else {
            nowMillis()
        }
    }

    /** Time since the last successful sync, or null before the first one. */
    fun millisSinceSuccess(): Long? =
        lastSuccessNanos?.let { (monotonicNanos() - it) / 1_000_000 }

    /**
     * Delay before the next periodic sync is due: now when none ran yet or the
     * last is over [RESYNC_INTERVAL_MS] old (clock was off screen), else the
     * next [resyncSecond] at least [MIN_RESYNC_GAP_MS] after the last
     * attempt. Activity recreation (theme or language change) restarts the
     * resync loop; without this every recreate would fire an NTP query.
     */
    fun millisUntilResync(): Long {
        val last = lastSyncAttemptNanos ?: return 0L
        val sinceLast = (monotonicNanos() - last) / 1_000_000
        if (sinceLast >= RESYNC_INTERVAL_MS) return 0L
        return millisToResyncSecond(MIN_RESYNC_GAP_MS - sinceLast)
    }

    /**
     * Delay to the next [resyncSecond] of the NTP clock that is at least
     * [atLeastMillis] away (the resync loop right after starting a sync, whose
     * attempt time the worker thread may not have stamped yet).
     */
    fun millisToResyncSecond(atLeastMillis: Long = MIN_RESYNC_GAP_MS): Long {
        var delay = Math.floorMod(resyncSecond * 1000L - nowMillis(), 60_000L)
        while (delay < atLeastMillis) delay += 60_000L
        return delay
    }

    /**
     * A sync started at [second] may still be running, and move the clock,
     * once the countdown window (last [window] seconds) has opened.
     */
    fun resyncHitsCountdown(second: Int, window: Int, countdownEnabled: Boolean): Boolean =
        countdownEnabled && window > 0 && second + RESYNC_MARGIN_SECONDS > 60 - window

    /** Test hook: forget every sync so each test starts from a clean clock. */
    internal fun resetForTest() {
        offsetMillis = 0L
        hasOffset = false
        lastSyncResult = SyncState.Idle
        lastSyncServer = null
        lastSyncAttemptNanos = null
        lastSuccessNanos = null
        lastSuccessWallMillis = null
        lastSuccessErrorBound = null
        onSample = null
        preferredServer = null
        customServer = null
        resyncSecond = DEFAULT_RESYNC_SECOND
        timeSource = SOURCE_NTP
        listeners.clear()
        query = NtpClient::queryBest
        systemClock = System::currentTimeMillis
        monotonicNanos = System::nanoTime
    }

    /** Blocking benchmark of all servers; call from a background thread. */
    fun benchmarkBlocking(): List<NtpClient.ServerStat> =
        NtpClient.benchmark(candidates)
}
