package com.mcpengu1.countdownclocksale.time

/**
 * The accuracy line under the clock: how far the shown milliseconds can be
 * trusted (± error bound of the offset in use) and how old that offset is.
 * Pure; the activity turns it into localized text and a color.
 */
object SyncBadge {

    /** Synced longer ago than this: the periodic resync is failing or paused. */
    const val STALE_MS = 3 * TimeRepository.RESYNC_INTERVAL_MS

    /** Younger than this reads "just now". */
    const val JUST_NOW_MS = 10_000L

    enum class Level { NORMAL, WARN, ERROR }

    enum class Kind {
        /** "±12 ms · 30 s ago" */
        SYNCED,
        /** First sync still running, nothing to show yet. */
        SYNCING,
        /** Last sync failed; an older offset is still applied. */
        FAILED_KEPT,
        /** Never synced: the clock is the phone's own. */
        FAILED_NONE,
        /** NTP turned off in Settings. */
        SYSTEM,
    }

    data class Badge(
        val kind: Kind,
        val level: Level,
        val errorBoundMs: Long?,
        val ageMs: Long?,
    )

    /**
     * @param ageMs time since the last successful sync (null: none yet).
     * @param errorBoundMs that sync's error bound.
     */
    fun compute(
        state: TimeRepository.SyncState,
        isNtp: Boolean,
        ageMs: Long?,
        errorBoundMs: Long?,
    ): Badge {
        if (!isNtp) return Badge(Kind.SYSTEM, Level.NORMAL, null, null)
        val synced = ageMs != null && errorBoundMs != null
        return when (state) {
            is TimeRepository.SyncState.Failed ->
                if (state.keptOffset && synced) {
                    Badge(Kind.FAILED_KEPT, Level.WARN, errorBoundMs, ageMs)
                } else {
                    Badge(Kind.FAILED_NONE, Level.ERROR, null, null)
                }
            // A periodic resync in flight keeps showing the offset in use
            // (no "syncing…" flash every minute).
            else -> if (synced) {
                Badge(
                    Kind.SYNCED, if (ageMs!! >= STALE_MS) Level.WARN else Level.NORMAL,
                    errorBoundMs, ageMs,
                )
            } else {
                Badge(Kind.SYNCING, Level.NORMAL, null, null)
            }
        }
    }
}
