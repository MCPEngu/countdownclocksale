package com.mcpengu1.countdownclocksale.history

import java.io.File

/**
 * One successful NTP sync, or a [isBreak] marker: the system clock was set
 * (ACTION_TIME_CHANGED) and offsets before and after can't be compared.
 */
data class SyncSample(
    /** NTP-corrected time of the sync (the chart's x axis). */
    val wallMillis: Long,
    /** ntp - system: positive = the phone's clock is behind. */
    val offsetMs: Long,
    val errorBoundMs: Long,
    val delayMs: Long,
    val server: String,
) {
    val isBreak: Boolean get() = server == BREAK

    companion object {
        /** [server] of a break marker; never a host (normalizeHost). */
        const val BREAK = "#break"

        fun breakAt(wallMillis: Long) = SyncSample(wallMillis, 0, 0, 0, BREAK)
    }
}

/**
 * Append-only sync history in a small tab-separated file (one line per
 * sample): appending is one short write, unlike rewriting SharedPreferences.
 * Kept to the last [MAX_SAMPLES] / [MAX_AGE_MS], trimmed on load and every
 * [TRIM_EVERY] appends. Blocking: call off the main thread.
 *
 * @param now wall clock for the age limit.
 */
class SyncHistoryStore(
    private val file: File,
    private val now: () -> Long = System::currentTimeMillis,
) {

    private var appendsSinceTrim = 0

    @Synchronized
    fun append(sample: SyncSample) {
        file.parentFile?.mkdirs()
        file.appendText(encode(sample) + "\n")
        if (++appendsSinceTrim >= TRIM_EVERY) load()
    }

    /** All kept samples, oldest first; rewrites the file when it trims. */
    @Synchronized
    fun load(): List<SyncSample> {
        appendsSinceTrim = 0
        if (!file.exists()) return emptyList()
        val lines = file.readLines()
        val parsed = lines.mapNotNull(::decode)
        val oldest = now() - MAX_AGE_MS
        val kept = parsed.filter { it.wallMillis >= oldest }.takeLast(MAX_SAMPLES)
        if (kept.size != lines.count { it.isNotEmpty() }) rewrite(kept)
        return kept
    }

    @Synchronized
    fun clear() {
        file.delete()
        appendsSinceTrim = 0
    }

    /** Write-then-rename: a crash mid-trim never loses the history. */
    private fun rewrite(samples: List<SyncSample>) {
        val tmp = File(file.path + ".tmp")
        tmp.writeText(samples.joinToString("") { encode(it) + "\n" })
        if (!tmp.renameTo(file)) {
            file.delete()
            tmp.renameTo(file)
        }
    }

    companion object {
        const val FILE_NAME = "sync_history.tsv"
        const val MAX_SAMPLES = 5_000
        const val MAX_AGE_MS = 30L * 24 * 60 * 60 * 1000
        const val TRIM_EVERY = 100

        internal fun encode(s: SyncSample): String =
            "${s.wallMillis}\t${s.offsetMs}\t${s.errorBoundMs}\t${s.delayMs}\t${s.server}"

        /** null for a malformed line (truncated write, older format). */
        internal fun decode(line: String): SyncSample? {
            val f = line.split('\t')
            if (f.size != 5 || f[4].isEmpty()) return null
            return SyncSample(
                wallMillis = f[0].toLongOrNull() ?: return null,
                offsetMs = f[1].toLongOrNull() ?: return null,
                errorBoundMs = f[2].toLongOrNull()?.takeIf { it >= 0 } ?: return null,
                delayMs = f[3].toLongOrNull()?.takeIf { it >= 0 } ?: return null,
                server = f[4],
            )
        }
    }
}
