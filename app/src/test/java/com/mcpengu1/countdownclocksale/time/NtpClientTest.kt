package com.mcpengu1.countdownclocksale.time

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class NtpClientTest {

    private val t0 = 1_793_000_000_123L

    /** Server reply echoing [origin] with receive/transmit times t1/t2. */
    private fun reply(
        t1: Long,
        t2: Long,
        origin: Long = t0,
        leap: Int = 0,
        mode: Int = 4,
        stratum: Int = 2,
        rootDispersion16: Long = 0,
    ): ByteArray {
        val packet = ByteArray(48)
        packet[0] = ((leap shl 6) or (4 shl 3) or mode).toByte()
        packet[1] = stratum.toByte()
        for (i in 0 until 4) {
            packet[8 + i] = (rootDispersion16 shr (8 * (3 - i))).toByte()
        }
        // Origin must equal the bytes we sent, i.e. buildRequest's transmit field.
        System.arraycopy(NtpClient.buildRequest(origin), 40, packet, 24, 8)
        NtpClient.writeTimestamp(packet, 32, t1)
        NtpClient.writeTimestamp(packet, 40, t2)
        return packet
    }

    private fun assertRejected(packet: ByteArray, length: Int = packet.size) {
        try {
            NtpClient.parseResponse(packet, length, t0, t0 + 20, "test")
        } catch (_: IllegalStateException) {
            return
        }
        throw AssertionError("packet should have been rejected")
    }

    @Test
    fun buildRequest_isClientModeV3WithTransmitTimestamp() {
        val request = NtpClient.buildRequest(t0)
        assertEquals(48, request.size)
        assertEquals(0x1B, request[0].toInt() and 0xFF)
        assertEquals(t0.toDouble(), NtpClient.readTimestampMillis(request, 40), 0.001)
    }

    @Test
    fun timestamp_roundTripsWithMillisecondPrecision() {
        val packet = ByteArray(48)
        val eraRollover = 2_085_978_496_000L // 2036-02-07T06:28:16Z, NTP seconds wrap
        for (millis in listOf(
            0L, 1L, 999L, t0,
            eraRollover - 1, eraRollover, eraRollover + 1,
            4_102_444_800_000L, // 2100-01-01
        )) {
            NtpClient.writeTimestamp(packet, 40, millis)
            assertEquals(millis.toDouble(), NtpClient.readTimestampMillis(packet, 40), 0.001)
        }
    }

    @Test
    fun parse_appliesFourTimestampFormula() {
        // Device is 250ms behind the server; 10ms each way; 2ms server turnaround.
        val trueOffset = 250L
        val t1 = t0 + 10 + trueOffset
        val t2 = t1 + 2
        val t3 = t0 + 22
        val result = NtpClient.parseResponse(reply(t1, t2), 48, t0, t3, "time.test")
        assertEquals(trueOffset, result.offsetMillis)
        assertEquals(20L, result.delayMillis)
        assertEquals(10L, result.errorBoundMillis)
        assertEquals(2, result.stratum)
        assertEquals("time.test", result.server)
    }

    @Test
    fun parse_negativeOffsetAndRootDispersion() {
        // Device 1.5s ahead; root dispersion 0x00008000 = 0.5s → +500ms bound.
        val t1 = t0 + 5 - 1500
        val t2 = t1
        val t3 = t0 + 10
        val result = NtpClient.parseResponse(
            reply(t1, t2, rootDispersion16 = 0x8000), 48, t0, t3, "s"
        )
        assertEquals(-1500L, result.offsetMillis)
        assertEquals(10L, result.delayMillis)
        assertEquals(505L, result.errorBoundMillis)
    }

    @Test
    fun parse_rejectsUntrustworthyReplies() {
        val t1 = t0 + 10
        assertRejected(reply(t1, t1, mode = 3))
        assertRejected(reply(t1, t1, stratum = 0)) // kiss-o'-death
        assertRejected(reply(t1, t1, stratum = 16))
        assertRejected(reply(t1, t1, leap = 3)) // unsynchronized
        assertRejected(reply(t1, t1, origin = t0 - 1)) // stale / spoofed
        assertRejected(reply(t1, t1), length = 47)
        assertRejected(reply(t1, t1 + 1000)) // server "took" longer than the RTT
        val zeroTransmit = reply(t1, t1).also { it.fill(0, 40, 48) }
        assertRejected(zeroTransmit)
    }

    @Test
    fun normalizeHost_acceptsNamesAndIps_rejectsJunk() {
        assertEquals("time.windows.com", NtpClient.normalizeHost("  Time.Windows.com. "))
        assertEquals("192.168.1.1", NtpClient.normalizeHost("192.168.1.1"))
        assertEquals("2001:db8::1", NtpClient.normalizeHost("2001:db8::1"))
        for (bad in listOf(null, "", "   ", "ntp://x.org", "x.org:123", "a b.org",
            "x.org/path", "-x.org", "x..org")) {
            assertNull(bad, NtpClient.normalizeHost(bad))
        }
    }

    private fun result(server: String, delay: Long, error: Long) =
        NtpClient.Result(offsetMillis = 5, delayMillis = delay, errorBoundMillis = error, stratum = 2, server = server)

    @Test
    fun mostAccurate_prefersTheSmallestErrorBound_notTheFastestReply() {
        // Measured on a phone: the fastest reply came from a server with 52ms
        // root dispersion.
        val pool = result("pool.ntp.org", delay = 18, error = 61)
        val cloudflare = result("time.cloudflare.com", delay = 22, error = 6)
        assertEquals(cloudflare, NtpClient.mostAccurate(listOf(pool, cloudflare)))
        val tieSlower = result("time.google.com", delay = 30, error = 6)
        assertEquals("a tie goes to the shorter round trip", cloudflare,
            NtpClient.mostAccurate(listOf(tieSlower, cloudflare)))
        assertNull(NtpClient.mostAccurate(emptyList()))
    }

    @Test
    fun queryBest_burstsEachServer_keepsTheBestSample() {
        val asked = mutableListOf<String>()
        // The radio wakes up on the first packet: later samples are tighter.
        val errors = mutableMapOf("a" to ArrayDeque(listOf(28L, 6L, 9L)), "b" to ArrayDeque(listOf(12L, 11L, 13L)))
        val best = NtpClient.queryBest(listOf("a", "b")) { server ->
            asked += server
            val e = errors.getValue(server).removeFirst()
            result(server, delay = e * 2, error = e)
        }
        assertEquals(listOf("a", "a", "a", "b", "b", "b"), asked)
        assertEquals("a", best!!.server)
        assertEquals(6L, best.errorBoundMillis)
    }

    @Test
    fun queryBest_stopsBurstingAServerThatDoesNotAnswer() {
        val asked = mutableListOf<String>()
        val best = NtpClient.queryBest(listOf("down", "up")) { server ->
            asked += server
            if (server == "down") throw java.net.SocketTimeoutException()
            result(server, delay = 20, error = 10)
        }
        assertEquals("one timeout, not three", listOf("down", "up", "up", "up"), asked)
        assertEquals("up", best!!.server)
        assertNull(NtpClient.queryBest(listOf("down")) { throw java.net.SocketTimeoutException() })
    }

    @Test
    fun benchmark_ranksTheFastestAccurateServerFirst() {
        // pool: fastest reply, but its own clock is ±52ms uncertain.
        val replies = mapOf(
            "pool.ntp.org" to listOf(result("pool.ntp.org", delay = 18, error = 61)),
            "time.cloudflare.com" to listOf(
                result("time.cloudflare.com", delay = 54, error = 28), // radio waking up
                result("time.cloudflare.com", delay = 10, error = 6),
            ),
            "time.google.com" to listOf(result("time.google.com", delay = 40, error = 21)),
        ).mapValues { ArrayDeque(it.value) }
        val stats = NtpClient.benchmark(replies.keys.toList()) { server ->
            replies.getValue(server).removeFirstOrNull() ?: throw java.net.SocketTimeoutException()
        }
        assertEquals(listOf("time.cloudflare.com", "time.google.com", "pool.ntp.org"), stats.map { it.server })
        assertEquals("its best sample, not its first", 10L, stats[0].minDelayMillis)
        assertEquals(6L, stats[0].errorBoundMillis)
    }

    @Test
    fun benchmark_stopsRetryingUnreachableServer() {
        val asked = mutableListOf<String>()
        val stats = NtpClient.benchmark(listOf("down", "up")) { server ->
            asked += server
            if (server == "down") throw java.net.SocketTimeoutException()
            result(server, delay = 20, error = 10)
        }
        assertEquals(listOf("down", "up", "up", "up", "up"), asked)
        assertEquals(listOf("up"), stats.map { it.server })
    }

    @Test
    fun normalizeHost_rejectsControlCharsUrlsPortsAndOversizedInput() {
        val maliciousInputs = listOf(
            null,
            "",
            "   ",
            "https://time.cloudflare.com",
            "time.cloudflare.com:123",
            "time.cloudflare.com/path",
            "time.cloudflare.com\t0\t0\t0\t#break", // TSV injection attempt
            "time.cloudflare.com\r\njected",        // CRLF injection attempt
            "time.cloudflare.com\u0000evil",        // Null-byte injection
            "-leading-hyphen.example.com",
            "a".repeat(254),                        // RFC 1035 >253 char limit
        )
        for (payload in maliciousInputs) {
            assertNull("must reject '$payload'", NtpClient.normalizeHost(payload))
        }
        assertEquals("time.cloudflare.com", NtpClient.normalizeHost("  TIME.Cloudflare.com. "))
        assertEquals("2606:4700:f1::1", NtpClient.normalizeHost("2606:4700:F1::1"))
    }

    /** Hits the real servers; run with NTP_LIVE=1 ./gradlew :app:testDebugUnitTest */
    @Test
    fun live_queryReturnsSaneResult() {
        assumeTrue(System.getenv("NTP_LIVE") == "1")
        val result = NtpClient.queryBest()
        assertNotNull("no NTP server reachable", result)
        result!!
        println("live NTP: $result")
        assertTrue(result.delayMillis in 0..2_000)
        assertTrue(result.stratum in 1..15)
        assertTrue(result.server in NtpClient.servers)
    }
}
