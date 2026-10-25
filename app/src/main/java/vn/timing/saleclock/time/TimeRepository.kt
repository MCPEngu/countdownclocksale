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

    const val PREFS_NAME = "sale_clock_prefs"
    const val KEY_PREFERRED_SERVER = "preferred_ntp_server"
    const val SERVER_AUTO = "auto"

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

    private var prefs: SharedPreferences? = null

    sealed interface SyncState {
        data object Idle : SyncState
        data object Syncing : SyncState
        data class Synced(val offset: Long, val errorBound: Long) : SyncState
        data object Failed : SyncState
    }

    fun init(context: Context) {
        prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val saved = prefs?.getString(KEY_PREFERRED_SERVER, SERVER_AUTO) ?: SERVER_AUTO
        preferredServer = if (saved == SERVER_AUTO) null else saved
    }

    /** @param server one of NtpClient.servers or SERVER_AUTO. */
    fun setPreferredServer(server: String) {
        prefs?.edit()?.putString(KEY_PREFERRED_SERVER, server)?.apply()
        preferredServer = if (server == SERVER_AUTO) null else server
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
