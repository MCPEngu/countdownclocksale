package com.mcpengu1.countdownclocksale.history

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import com.mcpengu1.countdownclocksale.time.NtpClient
import com.mcpengu1.countdownclocksale.time.TimeRepository
import java.io.File

/**
 * What ACTION_TIME_CHANGED does (SyncHistory.onClockChanged): a break in
 * the history, then an immediate resync whose offset undoes the step.
 */
class ClockChangeTest {

    @get:Rule
    val tmp = TemporaryFolder()

    /** True time; the phone's clock is [trueNow] + [phoneError]. */
    private var trueNow = 1_793_000_000_000L
    private var phoneError = -20L
    private var queries = 0
    private lateinit var store: SyncHistoryStore

    @Before
    fun setUp() {
        TimeRepository.resetForTest()
        TimeRepository.systemClock = { trueNow + phoneError }
        TimeRepository.monotonicNanos = { trueNow * 1_000_000 }
        // An ideal server: the offset is exactly what the phone is off by.
        TimeRepository.query = {
            queries++
            NtpClient.Result(-phoneError, 20, 12, 3, "time.cloudflare.com")
        }
        store = SyncHistoryStore(File(tmp.root, SyncHistoryStore.FILE_NAME)) { trueNow }
        TimeRepository.onSample = SyncHistory.recorder(store)
    }

    @After
    fun tearDown() = TimeRepository.resetForTest()

    @Test
    fun clockStep_marksBreak_andResyncsToTheTrueTime() {
        TimeRepository.syncNowBlocking()
        assertEquals(trueNow, TimeRepository.nowMillis())
        trueNow += 60_000

        // The user sets the clock a minute ahead: until the resync, the
        // kept offset shows a minute ahead too.
        phoneError += 60_000
        assertEquals(trueNow + 60_000, TimeRepository.nowMillis())
        SyncHistory.onClockChanged(store)
        assertEquals(trueNow, TimeRepository.nowMillis())
        trueNow += 20_000

        // …then back (automatic time): another break and resync.
        phoneError -= 60_000
        SyncHistory.onClockChanged(store)
        assertEquals(trueNow, TimeRepository.nowMillis())

        val history = store.load()
        assertEquals(listOf(false, true, false, true, false), history.map { it.isBreak })
        assertEquals(listOf(20L, -59_980L, 20L), history.filterNot { it.isBreak }.map { it.offsetMs })
        // Sync times and break markers are true times, whatever the phone's clock said.
        assertEquals(
            listOf(trueNow - 80_000, trueNow - 20_000, trueNow),
            history.filterNot { it.isBreak }.map { it.wallMillis }
        )
        assertEquals(
            listOf(trueNow - 20_000, trueNow),
            history.filter { it.isBreak }.map { it.wallMillis }
        )
        // Three segments: the step never joins one drift line.
        assertEquals(3, DriftAnalysis.segments(history).size)
        assertEquals(3, queries)
    }

    @Test
    fun clockStep_beforeAnySync_onlyMarksBreak() {
        SyncHistory.onClockChanged(store)
        assertEquals(0, queries)
        assertTrue(store.load().single().isBreak)
    }

    @Test
    fun clockStep_withNtpOff_onlyMarksBreak() {
        TimeRepository.syncNowBlocking()
        TimeRepository.timeSource = TimeRepository.SOURCE_SYSTEM
        SyncHistory.onClockChanged(store)
        assertEquals(1, queries)
        assertEquals(listOf(false, true), store.load().map { it.isBreak })
    }
}
