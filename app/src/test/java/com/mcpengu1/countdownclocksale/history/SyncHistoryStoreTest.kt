package com.mcpengu1.countdownclocksale.history

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SyncHistoryStoreTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private var now = 1_793_000_000_000L
    private lateinit var file: File
    private lateinit var store: SyncHistoryStore

    @Before
    fun setUp() {
        file = File(tmp.root, SyncHistoryStore.FILE_NAME)
        store = SyncHistoryStore(file) { now }
    }

    private fun sample(wall: Long, offset: Long = 10, server: String = "time.google.com") =
        SyncSample(wall, offset, errorBoundMs = 12, delayMs = 20, server = server)

    @Test
    fun emptyWhenNoFile() {
        assertEquals(emptyList<SyncSample>(), store.load())
    }

    @Test
    fun appendThenLoad_roundTripsInOrder_includingBreaks() {
        val samples = listOf(
            sample(now - 3000, offset = -5),
            SyncSample.breakAt(now - 2000),
            sample(now - 1000, offset = 300, server = "2001:db8::1"),
        )
        samples.forEach(store::append)
        assertEquals(samples, SyncHistoryStore(file) { now }.load())
        assertTrue(store.load()[1].isBreak)
    }

    @Test
    fun malformedLines_areSkippedAndDropped() {
        store.append(sample(now - 2000))
        file.appendText("garbage\n1\t2\t3\n\n123\tx\t1\t1\thost\n1\t2\t-3\t4\thost\n")
        store.append(sample(now - 1000))
        assertEquals(listOf(sample(now - 2000), sample(now - 1000)), store.load())
        assertEquals(2, file.readLines().size)
    }

    @Test
    fun decode_rejectsWrongFieldCount() {
        assertNull(SyncHistoryStore.decode("1\t2\t3\t4"))
        assertNull(SyncHistoryStore.decode("1\t2\t3\t4\t"))
        assertNull(SyncHistoryStore.decode("1\t2\t3\t4\thost\textra"))
    }

    @Test
    fun load_trimsOldSamples() {
        store.append(sample(now - SyncHistoryStore.MAX_AGE_MS - 1))
        store.append(sample(now - SyncHistoryStore.MAX_AGE_MS))
        store.append(sample(now))
        assertEquals(
            listOf(sample(now - SyncHistoryStore.MAX_AGE_MS), sample(now)),
            store.load()
        )
        assertEquals(2, file.readLines().size)
    }

    @Test
    fun load_keepsTheNewestMaxSamples() {
        val n = SyncHistoryStore.MAX_SAMPLES + 3
        file.writeText((0 until n).joinToString("") {
            SyncHistoryStore.encode(sample(now - n + it)) + "\n"
        })
        val loaded = store.load()
        assertEquals(SyncHistoryStore.MAX_SAMPLES, loaded.size)
        assertEquals(sample(now - SyncHistoryStore.MAX_SAMPLES), loaded.first())
        assertEquals(sample(now - 1), loaded.last())
    }

    @Test
    fun append_trimsEveryHundredAppends() {
        store.append(sample(now - SyncHistoryStore.MAX_AGE_MS - 1))
        repeat(SyncHistoryStore.TRIM_EVERY - 2) { store.append(sample(now)) }
        assertEquals(SyncHistoryStore.TRIM_EVERY - 1, file.readLines().size)
        store.append(sample(now))
        assertEquals(SyncHistoryStore.TRIM_EVERY - 1, file.readLines().size)
    }

    @Test
    fun clear_deletesEverything() {
        store.append(sample(now))
        store.clear()
        assertFalse(file.exists())
        assertEquals(emptyList<SyncSample>(), store.load())
    }
}
