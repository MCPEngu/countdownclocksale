package vn.timing.saleclock.time

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress

/**
 * Minimal SNTP client over UDP/123, mirroring the reference app's approach:
 * primary time.google.com with pool.ntp.org fallback.
 * Returns the server time at response receive, in epoch millis.
 */
object NtpClient {

    private const val NTP_PORT = 123
    private const val NTP_MODE_CLIENT = 3
    private const val NTP_VERSION = 3
    private const val NTP_PACKET_SIZE = 48
    private const val TIMEOUT_MS = 5_000

    private val servers = listOf("time.google.com", "pool.ntp.org")

    /** @return server epoch millis, or null when every server failed. */
    fun queryNow(): Long? {
        for (server in servers) {
            try {
                return request(server)
            } catch (_: Exception) {
                // try next server
            }
        }
        return null
    }

    private fun request(server: String): Long {
        DatagramSocket().use { socket ->
            socket.soTimeout = TIMEOUT_MS
            val address = InetAddress.getByName(server)

            val request = ByteArray(NTP_PACKET_SIZE)
            request[0] = ((NTP_MODE_CLIENT or (NTP_VERSION shl 3)).toByte())
            val sendPacket = DatagramPacket(request, request.size, address, NTP_PORT)
            socket.send(sendPacket)

            val response = ByteArray(NTP_PACKET_SIZE)
            val received = DatagramPacket(response, response.size)
            socket.receive(received)

            val serverSeconds = readUnsignedInt32(response, 40)
            val serverFraction = readUnsignedInt32(response, 44)

            val seconds = serverSeconds - 2_208_988_800L // NTP epoch (1900) → Unix epoch (1970)
            val millis = serverFraction * 1000L / (1L shl 32)
            val sentAt = System.currentTimeMillis()
            val receivedAt = System.currentTimeMillis()
            // Compensate half of round-trip: server time is a moment inside the exchange.
            val rtt = receivedAt - sentAt
            return seconds * 1000L + millis + rtt / 2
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
