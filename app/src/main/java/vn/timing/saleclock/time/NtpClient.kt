package vn.timing.saleclock.time

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress

/**
 * SNTP client over UDP/123. Queries both Google and Cloudflare and keeps the
 * sample with the smallest round-trip delay: NTP error is bounded by delay/2,
 * so the fastest exchange is the most trustworthy.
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
    private const val NTP_VERSION = 3
    private const val NTP_PACKET_SIZE = 48
    private const val TIMEOUT_MS = 5_000
    private const val BENCHMARK_SAMPLES = 4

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
     * Queries [preferred] (or every server when null) and returns the min-delay
     * result, or null when every attempt failed.
     * offsetMillis = ntpEpoch - deviceEpoch, applied on top of the system clock.
     */
    fun queryBest(preferred: String? = null): Result? {
        val candidates = if (preferred != null) listOf(preferred) else servers
        var best: Result? = null
        for (server in candidates) {
            try {
                val r = request(server)
                if (best == null || r.delayMillis < best.delayMillis) {
                    best = r
                }
            } catch (_: Exception) {
                // try next server
            }
        }
        return best
    }

    /**
     * Measures every server with [BENCHMARK_SAMPLES] queries each, keeping the
     * best (min-delay) sample per server. Sorted fastest first.
     */
    fun benchmark(): List<ServerStat> {
        val stats = mutableListOf<ServerStat>()
        for (server in servers) {
            var best: Result? = null
            repeat(BENCHMARK_SAMPLES) {
                try {
                    val r = request(server)
                    if (best == null || r.delayMillis < best.delayMillis) best = r
                } catch (_: Exception) {
                    // sample dropped
                }
            }
            best?.let {
                stats.add(
                    ServerStat(it.server, it.stratum, it.delayMillis,
                        it.offsetMillis, it.errorBoundMillis)
                )
            }
        }
        return stats.sortedBy { it.minDelayMillis }
    }

    private fun request(server: String): Result {
        DatagramSocket().use { socket ->
            socket.soTimeout = TIMEOUT_MS
            val address = InetAddress.getByName(server)

            val request = ByteArray(NTP_PACKET_SIZE)
            request[0] = (NTP_MODE_CLIENT or (NTP_VERSION shl 3)).toByte()
            socket.send(DatagramPacket(request, request.size, address, NTP_PORT))

            val response = ByteArray(NTP_PACKET_SIZE)
            val received = DatagramPacket(response, response.size)
            // All four timestamps must share one timeline: use the system clock
            // for the local pair. nanoTime has an arbitrary origin and cannot be
            // subtracted from the packet's Unix-epoch timestamps.
            val t0 = System.currentTimeMillis().toDouble()
            socket.receive(received)
            val t3 = System.currentTimeMillis().toDouble()

            val stratum = response[1].toInt() and 0xFF
            val rootDispMillis = readUnsignedInt32(response, 8) * 1000 / 65536

            val ntpEpoch = { b: ByteArray, o: Int ->
                val secs = readUnsignedInt32(b, o) - 2_208_988_800L
                val frac = readUnsignedInt32(b, o + 4)
                secs * 1000.0 + frac * 1000.0 / (1L shl 32)
            }
            // t1 = server receive time of our request, t2 = server transmit time of reply.
            val t1 = ntpEpoch(response, 32)
            val t2 = ntpEpoch(response, 40)

            val delay = (t3 - t0) - (t2 - t1)
            val offset = ((t1 - t0) + (t2 - t3)) / 2.0

            return Result(
                offsetMillis = Math.round(offset),
                delayMillis = Math.round(delay),
                errorBoundMillis = Math.round(delay / 2) + rootDispMillis,
                stratum = stratum,
                server = server,
            )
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
