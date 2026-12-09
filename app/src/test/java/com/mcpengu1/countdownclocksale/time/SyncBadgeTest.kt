package com.mcpengu1.countdownclocksale.time

import org.junit.Assert.assertEquals
import org.junit.Test
import com.mcpengu1.countdownclocksale.time.SyncBadge.Badge
import com.mcpengu1.countdownclocksale.time.SyncBadge.Kind
import com.mcpengu1.countdownclocksale.time.SyncBadge.Level
import com.mcpengu1.countdownclocksale.time.TimeRepository.SyncState

class SyncBadgeTest {

    private val synced = SyncState.Synced(offset = 40, errorBound = 12)

    @Test
    fun synced_recent_isNormal() {
        assertEquals(
            Badge(Kind.SYNCED, Level.NORMAL, 12, 30_000),
            SyncBadge.compute(synced, isNtp = true, ageMs = 30_000, errorBoundMs = 12)
        )
    }

    @Test
    fun synced_stale_isWarn() {
        assertEquals(
            Badge(Kind.SYNCED, Level.WARN, 12, SyncBadge.STALE_MS),
            SyncBadge.compute(synced, true, SyncBadge.STALE_MS, 12)
        )
        assertEquals(
            Level.NORMAL,
            SyncBadge.compute(synced, true, SyncBadge.STALE_MS - 1, 12).level
        )
    }

    @Test
    fun staleIsThreeResyncIntervals() {
        assertEquals(3 * TimeRepository.RESYNC_INTERVAL_MS, SyncBadge.STALE_MS)
    }

    @Test
    fun syncing_withoutPriorOffset() {
        assertEquals(
            Badge(Kind.SYNCING, Level.NORMAL, null, null),
            SyncBadge.compute(SyncState.Syncing, true, null, null)
        )
        assertEquals(
            Kind.SYNCING,
            SyncBadge.compute(SyncState.Idle, true, null, null).kind
        )
    }

    @Test
    fun syncing_withPriorOffset_keepsShowingIt() {
        assertEquals(
            Badge(Kind.SYNCED, Level.NORMAL, 8, 61_000),
            SyncBadge.compute(SyncState.Syncing, true, 61_000, 8)
        )
        assertEquals(
            Level.WARN,
            SyncBadge.compute(SyncState.Syncing, true, 5 * 60_000, 8).level
        )
    }

    @Test
    fun failed_keptOffset_isWarnWithAge() {
        assertEquals(
            Badge(Kind.FAILED_KEPT, Level.WARN, 12, 300_000),
            SyncBadge.compute(SyncState.Failed(keptOffset = true), true, 300_000, 12)
        )
    }

    @Test
    fun failed_noOffset_isError() {
        assertEquals(
            Badge(Kind.FAILED_NONE, Level.ERROR, null, null),
            SyncBadge.compute(SyncState.Failed(keptOffset = false), true, null, null)
        )
    }

    @Test
    fun ntpOff_isSystem_whateverTheState() {
        for (state in listOf(synced, SyncState.Syncing, SyncState.Failed(false))) {
            assertEquals(
                Badge(Kind.SYSTEM, Level.NORMAL, null, null),
                SyncBadge.compute(state, isNtp = false, ageMs = 1_000, errorBoundMs = 5)
            )
        }
    }
}
