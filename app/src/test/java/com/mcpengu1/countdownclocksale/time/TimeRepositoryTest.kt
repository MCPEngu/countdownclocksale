package com.mcpengu1.countdownclocksale.time

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class TimeRepositoryTest {

    private var systemNow = 1_793_000_000_000L
    private var monoNanos = 5_000_000_000L
    private var nextResult: NtpClient.Result? = null
    private val queriedServers = mutableListOf<List<String>>()

    @Before
    fun setUp() {
        TimeRepository.resetForTest()
        TimeRepository.systemClock = { systemNow }
        TimeRepository.monotonicNanos = { monoNanos }
        TimeRepository.query = { candidates ->
            queriedServers.add(candidates)
            nextResult
        }
    }

    @After
    fun tearDown() = TimeRepository.resetForTest()

    private fun result(offset: Long, server: String = "time.cloudflare.com") =
        NtpClient.Result(offset, delayMillis = 20, errorBoundMillis = 12, stratum = 3, server = server)

    /** Moves both clocks forward (the device clock ticks with real time). */
    private fun advance(millis: Long) {
        systemNow += millis
        monoNanos += millis * 1_000_000
    }

    @Test
    fun resync_dueImmediatelyBeforeFirstSync_thenAtResyncSecond() {
        // systemNow is :20 of its minute; start at :05.
        systemNow -= 15_000
        assertEquals(0L, TimeRepository.millisUntilResync())
        nextResult = result(offset = 0)
        TimeRepository.syncNowBlocking()
        assertEquals(35_000L, TimeRepository.millisUntilResync())
        advance(10_000)
        assertEquals(25_000L, TimeRepository.millisUntilResync())
    }

    @Test
    fun resync_tooSoonAfterLastSync_skipsToNextMinute() {
        nextResult = result(offset = 0)
        TimeRepository.syncNowBlocking() // at :20, only 20 s before :40
        assertEquals(80_000L, TimeRepository.millisUntilResync())
        advance(15_000)
        assertEquals(65_000L, TimeRepository.millisUntilResync())
    }

    @Test
    fun resync_overdueAfterInterval_runsNow() {
        nextResult = result(offset = 0)
        TimeRepository.syncNowBlocking()
        advance(60_000)
        assertEquals(0L, TimeRepository.millisUntilResync())
    }

    @Test
    fun resync_failedAttemptAlsoCounts() {
        nextResult = null
        TimeRepository.syncNowBlocking()
        advance(1_000)
        assertEquals(79_000L, TimeRepository.millisUntilResync())
    }

    @Test
    fun resyncSecond_followsNtpClockNotSystemClock() {
        nextResult = result(offset = 18_000)
        TimeRepository.syncNowBlocking() // system :20 = NTP :38
        assertEquals(62_000L, TimeRepository.millisToResyncSecond())
        assertEquals(2_000L, TimeRepository.millisToResyncSecond(atLeastMillis = 0))
    }

    @Test
    fun resyncSecond_neverCloserThanMinimum() {
        systemNow += 20_000 // :40.000
        assertEquals(60_000L, TimeRepository.millisToResyncSecond())
        systemNow -= 10 // :39.990, a handler firing a hair early
        assertEquals(60_010L, TimeRepository.millisToResyncSecond())
        systemNow += 1_010 // :41
        assertEquals(59_000L, TimeRepository.millisToResyncSecond())
    }

    @Test
    fun resyncSecond_userChoice() {
        TimeRepository.resyncSecond = 50 // now :20
        assertEquals(30_000L, TimeRepository.millisToResyncSecond())
        TimeRepository.resyncSecond = 0
        assertEquals(40_000L, TimeRepository.millisToResyncSecond())
        TimeRepository.resyncSecond = 99
        assertEquals(59, TimeRepository.resyncSecond)
    }

    @Test
    fun resyncHitsCountdown_whenASlowSyncReachesTheWindow() {
        // 3 s window opens at :57; a sync may take 5 s.
        assertFalse(TimeRepository.resyncHitsCountdown(52, 3, true))
        assertTrue(TimeRepository.resyncHitsCountdown(53, 3, true))
        assertTrue(TimeRepository.resyncHitsCountdown(58, 3, true))
        // 10 s window opens at :50: the default :40 still clears it.
        assertFalse(TimeRepository.resyncHitsCountdown(40, 10, true))
        assertTrue(TimeRepository.resyncHitsCountdown(46, 10, true))
        // Right after :00 is fine; no countdown, nothing to hit.
        assertFalse(TimeRepository.resyncHitsCountdown(0, 10, true))
        assertFalse(TimeRepository.resyncHitsCountdown(58, 3, false))
    }

    @Test
    fun defaultsToNtpSourceWithZeroOffset() {
        assertEquals(TimeRepository.SOURCE_NTP, TimeRepository.timeSource)
        assertEquals(systemNow, TimeRepository.nowMillis())
    }

    @Test
    fun successfulSync_appliesOffsetToNow() {
        nextResult = result(offset = 1_234)
        val state = TimeRepository.syncNowBlocking()
        assertEquals(TimeRepository.SyncState.Synced(1_234, 12), state)
        assertEquals("time.cloudflare.com", TimeRepository.lastSyncServer)
        assertEquals(systemNow + 1_234, TimeRepository.nowMillis())
        systemNow += 500
        assertEquals(systemNow + 1_234, TimeRepository.nowMillis())
    }

    @Test
    fun systemSource_ignoresOffset() {
        nextResult = result(offset = -800)
        TimeRepository.syncNowBlocking()
        TimeRepository.timeSource = TimeRepository.SOURCE_SYSTEM
        assertEquals(systemNow, TimeRepository.nowMillis())
        TimeRepository.timeSource = TimeRepository.SOURCE_NTP
        assertEquals(systemNow - 800, TimeRepository.nowMillis())
    }

    @Test
    fun failedResync_keepsPreviousOffset() {
        nextResult = result(offset = 300)
        TimeRepository.syncNowBlocking()
        nextResult = null
        val state = TimeRepository.syncNowBlocking()
        assertEquals(TimeRepository.SyncState.Failed(keptOffset = true), state)
        assertEquals(systemNow + 300, TimeRepository.nowMillis())
    }

    @Test
    fun failedFirstSync_fallsBackToSystemTime() {
        nextResult = null
        val state = TimeRepository.syncNowBlocking()
        assertEquals(TimeRepository.SyncState.Failed(keptOffset = false), state)
        assertNull(TimeRepository.lastSyncServer)
        assertEquals(systemNow, TimeRepository.nowMillis())
    }

    @Test
    fun preferredServer_isPassedToQuery() {
        nextResult = result(offset = 0, server = "time.google.com")
        TimeRepository.syncNowBlocking()
        TimeRepository.setPreferredServer("time.google.com")
        TimeRepository.syncNowBlocking()
        assertEquals(listOf(NtpClient.servers, listOf("time.google.com")), queriedServers)
    }

    @Test
    fun customServer_joinsAutoCandidates_andCanBePinned() {
        nextResult = result(offset = 0, server = "ntp.example.vn")
        TimeRepository.setCustomServer("ntp.example.vn")
        TimeRepository.syncNowBlocking()
        TimeRepository.setPreferredServer("ntp.example.vn")
        TimeRepository.syncNowBlocking()
        assertEquals(
            listOf(NtpClient.servers + "ntp.example.vn", listOf("ntp.example.vn")),
            queriedServers
        )
    }

    @Test
    fun customServer_sameAsBuiltIn_isNotQueriedTwice() {
        TimeRepository.setCustomServer("time.google.com")
        TimeRepository.syncNowBlocking()
        assertEquals(listOf(NtpClient.servers), queriedServers)
    }

    @Test
    fun listeners_seeSyncingThenResult_andCanUnsubscribeDuringCallback() {
        val seen = mutableListOf<TimeRepository.SyncState>()
        lateinit var listener: () -> Unit
        listener = {
            seen.add(TimeRepository.lastSyncResult)
            // Removing from inside a callback must not throw
            // ConcurrentModificationException (worker thread vs UI).
            if (TimeRepository.lastSyncResult !is TimeRepository.SyncState.Syncing) {
                TimeRepository.removeListener(listener)
            }
        }
        TimeRepository.addListener(listener)
        nextResult = result(offset = 5)
        TimeRepository.syncNowBlocking()
        TimeRepository.syncNowBlocking()
        assertEquals(
            listOf(TimeRepository.SyncState.Syncing, TimeRepository.SyncState.Synced(5, 12)),
            seen
        )
    }

    @Test
    fun successAge_isMonotonic_andFailuresDontResetIt() {
        assertNull(TimeRepository.millisSinceSuccess())
        assertNull(TimeRepository.lastSuccessErrorBound)
        nextResult = result(offset = 10)
        TimeRepository.syncNowBlocking()
        assertEquals(0L, TimeRepository.millisSinceSuccess())
        assertEquals(12L, TimeRepository.lastSuccessErrorBound)
        monoNanos += 90_000_000_000L
        // A system clock step must not change the age.
        systemNow -= 3_600_000L
        nextResult = null
        TimeRepository.syncNowBlocking()
        assertEquals(90_000L, TimeRepository.millisSinceSuccess())
        assertEquals(12L, TimeRepository.lastSuccessErrorBound)
    }

    @Test
    fun onSample_reportsSuccessesWithCorrectedWallTime() {
        val samples = mutableListOf<Pair<NtpClient.Result, Long>>()
        TimeRepository.onSample = { r, wall -> samples.add(r to wall) }
        nextResult = result(offset = 250)
        TimeRepository.syncNowBlocking()
        nextResult = null
        TimeRepository.syncNowBlocking()
        assertEquals(listOf(result(offset = 250) to systemNow + 250), samples)
    }

    @Test
    fun syncNowBlocking_recordsSampleBeforeNotifyingSyncedListeners() {
        val events = mutableListOf<String>()
        TimeRepository.onSample = { _, _ -> events += "sample" }
        TimeRepository.addListener {
            if (TimeRepository.lastSyncResult is TimeRepository.SyncState.Synced) {
                events += "listener"
            }
        }
        nextResult = result(offset = 10)
        TimeRepository.syncNowBlocking()
        assertEquals(listOf("sample", "listener"), events)
    }

    @Test
    fun estimatedWallMillis_ignoresSystemClockStepAfterSync() {
        assertEquals(systemNow, TimeRepository.estimatedWallMillis())
        nextResult = result(offset = 500)
        TimeRepository.syncNowBlocking()
        val syncedAt = systemNow + 500
        assertEquals(syncedAt, TimeRepository.estimatedWallMillis())
        // Advance monotonic clock by 12s while system clock jumps +5 minutes.
        monoNanos += 12_000_000_000L
        systemNow += 300_000L
        assertEquals(syncedAt + 12_000L, TimeRepository.estimatedWallMillis())
    }
}
