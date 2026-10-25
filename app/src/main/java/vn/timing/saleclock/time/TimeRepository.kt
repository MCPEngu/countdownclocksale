package vn.timing.saleclock.time

/**
 * Holds the wall clock used everywhere in the app.
 *
 * timeSource: "system" → System.currentTimeMillis(); "ntp" → system clock plus
 * the offset measured at the last successful sync, so per-tick reads are pure
 * arithmetic (no network on the clock path).
 */
object TimeRepository {

    var timeSource: String = "system"
        set(value) {
            field = value
            listeners.forEach { it() }
        }

    var lastSyncResult: SyncState = SyncState.Idle
        private set

    /** ntpEpoch - systemEpoch at the moment of the sync. */
    private var offsetMillis: Long = 0L

    private val syncLock = Any()
    private val listeners = mutableListOf<() -> Unit>()

    sealed interface SyncState {
        data object Idle : SyncState
        data object Syncing : SyncState
        data class Synced(val offset: Long) : SyncState
        data object Failed : SyncState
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
        val serverNow = NtpClient.queryNow()
        lastSyncResult = if (serverNow == null) {
            SyncState.Failed
        } else {
            offsetMillis = serverNow - System.currentTimeMillis()
            SyncState.Synced(offsetMillis)
        }
        listeners.forEach { it() }
        lastSyncResult
    }
}
