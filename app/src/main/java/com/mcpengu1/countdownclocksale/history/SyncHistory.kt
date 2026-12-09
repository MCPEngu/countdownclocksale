package com.mcpengu1.countdownclocksale.history

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import com.mcpengu1.countdownclocksale.time.NtpClient
import com.mcpengu1.countdownclocksale.time.TimeRepository
import java.io.File
import java.util.concurrent.Executors

/**
 * Process-wide sync history: records every successful NTP sync, and marks
 * system clock changes. Installed once from [com.mcpengu1.countdownclocksale.SaleClockApp]
 * so it records whichever screen triggered the sync.
 */
object SyncHistory {

    private var store: SyncHistoryStore? = null

    /** Off the main thread: file writes for the break markers, the history screen's loads. */
    val io = Executors.newSingleThreadExecutor()

    fun store(context: Context): SyncHistoryStore = synchronized(this) {
        store ?: SyncHistoryStore(
            File(context.applicationContext.filesDir, SyncHistoryStore.FILE_NAME),
            TimeRepository::nowMillis,
        ).also { store = it }
    }

    fun install(context: Context) {
        val store = store(context)
        TimeRepository.onSample = recorder(store)
        ContextCompat.registerReceiver(
            context.applicationContext,
            object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    io.execute { onClockChanged(store) }
                }
            },
            IntentFilter(Intent.ACTION_TIME_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }

    /**
     * Appends each sync to [store]. Called on the sync worker thread, before
     * the listeners hear of the sync, so the history screen reloads with it.
     */
    internal fun recorder(store: SyncHistoryStore): (NtpClient.Result, Long) -> Unit =
        { result, wallMillis ->
            store.append(
                SyncSample(
                    wallMillis, result.offsetMillis, result.errorBoundMillis,
                    result.delayMillis, result.server,
                )
            )
        }

    /**
     * The system clock was set (the user, network time): the offsets before
     * and after don't belong to one drift line. The offset in use is stale
     * now too — resync rather than wait up to a minute. Blocking.
     */
    internal fun onClockChanged(store: SyncHistoryStore) {
        store.append(SyncSample.breakAt(TimeRepository.estimatedWallMillis()))
        if (TimeRepository.isNtp && TimeRepository.lastSuccessNanos != null) {
            TimeRepository.syncNowBlocking()
        }
    }
}
