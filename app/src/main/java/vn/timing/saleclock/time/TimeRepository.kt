package vn.timing.saleclock.time

import android.content.Context
import android.content.SharedPreferences

/**
 * Holds the wall clock used everywhere in the app.
 *
 * timeSource: "system" → System.currentTimeMillis(); "ntp" → system clock plus
 * the offset measured at the last successful sync, so per-tick reads are pure
 * arithmetic (no network on the clock path).
 *
 * preferredServer: null = auto (min-delay among all servers each sync),
 * or one of NtpClient.servers to pin the sync target.
 */
object TimeRepository {

    var timeSource: String = "system"
        set(value) {
            field = value
            listeners.forEach { it() }
        }

    var lastSyncResult: SyncState = SyncState.Idle
        private set

    var lastSyncServer: String? = null
        private set

    var preferredServer: String? = null
        private set

    /** ntpEpoch - deviceEpoch at the moment of the sync. */
    private var offsetMillis: Long = 0L

    private val syncLock = Any()
    private val listeners = mutableListOf<() -> Unit>()

    sealed interface SyncState {
        data object Idle : SyncState
        data object Syncing : SyncState
        data class Synced(val offset: Long, val errorBound: Long) : SyncState
        data object Failed : SyncState
    }

    /** @param server one of NtpClient.servers or null for auto. */
    fun setPreferredServer(server: String?) {
        preferredServer = server
        listeners.forEach { it() }
    }

    fun addListener(listener: () -> Unit) {
        listeners.add(listener)
    }

    fun removeListener(listener: () -> Unit) {
        listeners.remove(listener)
    }

    fun nowMillis(): Long = when (timeSource) {
        "ntp" -> System.currentTimeMillis() + offsetMillis
        else -> System.currentTimeMillis()
    }

    /** Blocking sync; call from a background thread. */
    fun syncNowBlocking(): SyncState = synchronized(syncLock) {
        lastSyncResult = SyncState.Syncing
        listeners.forEach { it() }
        val best = NtpClient.queryBest(preferredServer)
        lastSyncResult = if (best == null) {
            lastSyncServer = null
            SyncState.Failed
        } else {
            offsetMillis = best.offsetMillis
            lastSyncServer = best.server
            SyncState.Synced(best.offsetMillis, best.errorBoundMillis)
        }
        listeners.forEach { it() }
        lastSyncResult
    }

    /** Blocking benchmark of all servers; call from a background thread. */
    fun benchmarkBlocking(): List<NtpClient.ServerStat> =
        NtpClient.benchmark()
}
