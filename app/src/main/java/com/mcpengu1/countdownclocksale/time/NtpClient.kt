package com.mcpengu1.countdownclocksale.time

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress

/**
 * SNTP client over UDP/123. Queries every server a few times and keeps the
 * sample with the smallest error bound: delay/2 (the reply can be anywhere
 * in the round trip) plus the server's own root dispersion. The shortest
 * round trip alone is not enough — measured 2026-10-28 on a phone,
 * pool.ntp.org answered in 18ms but with ±61ms (52ms dispersion) against
 * Cloudflare's ±6ms. A burst, because a phone's first packet after idle
 * often waits for the Wi-Fi radio to wake up (54ms vs 10ms round trips).
 *
 * Measured (2026-10-26, from this network):
 *  - time.cloudflare.com: RTT ~22ms, stratum 3
 *  - time.google.com:     RTT ~45ms, stratum 1
 *  - the two servers' clocks agree within ±1.3ms
 * Both are far more precise than any HTTP time endpoint (±500ms+).
 */
object NtpClient {

    private const val NTP_PORT = 123
    private const val NTP_MODE_CLIENT = 3
    private const val NTP_MODE_SERVER = 4
    private const val LEAP_UNSYNCHRONIZED = 3
    private const val MAX_STRATUM = 15
    private const val NTP_UNIX_DELTA_SECONDS = 2_208_988_800L
    private const val NTP_VERSION = 3
    private const val NTP_PACKET_SIZE = 48
    private const val TIMEOUT_MS = 5_000
    private const val BENCHMARK_SAMPLES = 4
    /** Per server and sync (every minute): 3 × 3 small UDP packets. */
    private const val SYNC_SAMPLES = 3

    val servers = listOf("time.cloudflare.com", "time.google.com", "pool.ntp.org")

    data class Result(
        val offsetMillis: Long,
        val delayMillis: Long,
        val errorBoundMillis: Long,
        val stratum: Int,
        val server: String,
    )

    data class ServerStat(
        val server: String,
        val stratum: Int,
        val minDelayMillis: Long,
        val offsetMillis: Long,
        val errorBoundMillis: Long,
    )

    /**
     * Queries every server in [candidates] [SYNC_SAMPLES] times and returns
     * the [mostAccurate] result, or null when every attempt failed.
     * offsetMillis = ntpEpoch - deviceEpoch, applied on top of the system clock.
     */
    fun queryBest(candidates: List<String> = servers): Result? = queryBest(candidates, ::request)

    internal fun queryBest(candidates: List<String>, request: (String) -> Result): Result? {
        val results = mutableListOf<Result>()
        for (server in candidates) {
            for (sample in 1..SYNC_SAMPLES) {
                try {
                    results += request(server)
                } catch (_: Exception) {
                    // Unreachable (or a dropped packet): don't wait out more
                    // timeouts on it, try the next server.
                    break
                }
            }
        }
        return mostAccurate(results)
    }

    /** Smallest error bound; a tie goes to the shorter round trip. */
    internal fun mostAccurate(results: List<Result>): Result? =
        results.minWithOrNull(compareBy<Result> { it.errorBoundMillis }.thenBy { it.delayMillis })

    /**
     * Measures every server in [candidates] with [BENCHMARK_SAMPLES] queries
     * each, keeping the [mostAccurate] sample per server. Best first: the
     * smallest error bound (delay/2 + root dispersion) — the fastest server,
     * unless its clock is itself uncertain — then the shorter round trip.
     */
    fun benchmark(candidates: List<String> = servers): List<ServerStat> = benchmark(candidates, ::request)

    internal fun benchmark(candidates: List<String>, request: (String) -> Result): List<ServerStat> {
        val stats = mutableListOf<ServerStat>()
        for (server in candidates) {
            val samples = mutableListOf<Result>()
            for (sample in 1..BENCHMARK_SAMPLES) {
                try {
                    samples += request(server)
                } catch (_: Exception) {
                    // Unreachable server: don't wait out 4× timeouts on it.
                    break
                }
            }
            mostAccurate(samples)?.let {
                stats.add(
                    ServerStat(it.server, it.stratum, it.delayMillis,
                        it.offsetMillis, it.errorBoundMillis)
                )
            }
        }
        return stats.sortedWith(compareBy<ServerStat> { it.errorBoundMillis }.thenBy { it.minDelayMillis })
    }

    /**
     * User-typed host → trimmed host, or null when it cannot be an NTP host
     * (blank, whitespace, URL scheme/path/port). Accepts names and IPv4/IPv6.
     */
    fun normalizeHost(input: String?): String? {
        val host = input?.trim()?.trimEnd('.')?.lowercase() ?: return null
        if (host.isEmpty() || host.length > 253) return null
        return host.takeIf { HOST_REGEX.matches(it) || IPV6_REGEX.matches(it) }
    }

    private val HOST_REGEX =
        Regex("^[a-z0-9]([a-z0-9-]{0,62}[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]{0,62}[a-z0-9])?)*$")
    private val IPV6_REGEX = Regex("^[0-9a-f:]*:[0-9a-f:.]*$")

    private fun request(server: String): Result {
        DatagramSocket().use { socket ->
            socket.soTimeout = TIMEOUT_MS
            val address = InetAddress.getByName(server)

            // All four timestamps must share one timeline: use the system clock
            // for the local pair. nanoTime has an arbitrary origin and cannot be
            // subtracted from the packet's Unix-epoch timestamps.
            val t0 = System.currentTimeMillis()
            val request = buildRequest(t0)
            socket.send(DatagramPacket(request, request.size, address, NTP_PORT))

            val response = ByteArray(NTP_PACKET_SIZE)
            val received = DatagramPacket(response, response.size)
            socket.receive(received)
            val t3 = System.currentTimeMillis()

            return parseResponse(response, received.length, t0, t3, server)
        }
    }

    /** Client request carrying [t0] as transmit timestamp (echoed back as origin). */
    internal fun buildRequest(t0: Long): ByteArray {
        val request = ByteArray(NTP_PACKET_SIZE)
        request[0] = (NTP_MODE_CLIENT or (NTP_VERSION shl 3)).toByte()
        writeTimestamp(request, 40, t0)
        return request
    }

    /**
     * Validates a server reply and applies the four-timestamp formula.
     * Throws [IllegalStateException] for replies that must not be trusted:
     * wrong mode, kiss-o'-death / unsynchronized server, or an origin
     * timestamp that does not echo our request (stale or spoofed packet).
     */
    internal fun parseResponse(
        response: ByteArray,
        length: Int,
        t0: Long,
        t3: Long,
        server: String,
    ): Result {
        check(length >= NTP_PACKET_SIZE) { "short packet: $length" }
        val leap = (response[0].toInt() shr 6) and 0x3
        val mode = response[0].toInt() and 0x7
        val stratum = response[1].toInt() and 0xFF
        check(mode == NTP_MODE_SERVER) { "unexpected mode $mode" }
        check(leap != LEAP_UNSYNCHRONIZED) { "server clock unsynchronized" }
        check(stratum in 1..MAX_STRATUM) { "bad stratum $stratum" }
        check(readTimestampRaw(response, 24) == readTimestampRaw(buildRequest(t0), 40)) {
            "origin timestamp mismatch"
        }
        check(readTimestampRaw(response, 40) != 0L) { "zero transmit timestamp" }

        val rootDispMillis = readUnsignedInt32(response, 8) * 1000 / 65536
        // t1 = server receive time of our request, t2 = server transmit time of reply.
        val t1 = readTimestampMillis(response, 32)
        val t2 = readTimestampMillis(response, 40)

        val delay = (t3 - t0) - (t2 - t1)
        val offset = ((t1 - t0) + (t2 - t3)) / 2.0
        check(delay >= 0) { "negative delay $delay" }

        return Result(
            offsetMillis = Math.round(offset),
            delayMillis = Math.round(delay),
            errorBoundMillis = Math.round(delay / 2) + rootDispMillis,
            stratum = stratum,
            server = server,
        )
    }

    /**
     * NTP 64-bit timestamp at [offset] → Unix epoch millis (fractional).
     * The 32-bit seconds field wraps on 2036-02-07; per RFC 4330 §3 a clear
     * MSB means era 1 (2036–2104), a set MSB era 0 (1968–2036).
     */
    internal fun readTimestampMillis(buffer: ByteArray, offset: Int): Double {
        val raw = readUnsignedInt32(buffer, offset)
        val era = if (raw and 0x8000_0000L == 0L) 1L shl 32 else 0L
        val secs = raw + era - NTP_UNIX_DELTA_SECONDS
        val frac = readUnsignedInt32(buffer, offset + 4)
        return secs * 1000.0 + frac * 1000.0 / (1L shl 32)
    }

    internal fun writeTimestamp(buffer: ByteArray, offset: Int, unixMillis: Long) {
        val secs = unixMillis / 1000 + NTP_UNIX_DELTA_SECONDS
        val frac = (unixMillis % 1000) * (1L shl 32) / 1000
        writeUnsignedInt32(buffer, offset, secs)
        writeUnsignedInt32(buffer, offset + 4, frac)
    }

    private fun readTimestampRaw(buffer: ByteArray, offset: Int): Long =
        (readUnsignedInt32(buffer, offset) shl 32) or readUnsignedInt32(buffer, offset + 4)

    private fun writeUnsignedInt32(buffer: ByteArray, offset: Int, value: Long) {
        for (i in 0 until 4) {
            buffer[offset + i] = (value shr (8 * (3 - i))).toByte()
        }
    }

    private fun readUnsignedInt32(buffer: ByteArray, offset: Int): Long {
        var value = 0L
        for (i in 0 until 4) {
            value = (value shl 8) or (buffer[offset + i].toLong() and 0xFF)
        }
        return value
    }
}
