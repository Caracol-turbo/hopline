package dev.hopline.join

import java.net.InetSocketAddress
import java.net.SocketAddress

/**
 * Keep-alive grace for guests that come in through Hopline's own tunnel.
 *
 * The P2P/relay engine connects to the integrated server from a loopback address. On 1.20.1
 * (no chunk batching) a joining guest receives several MB at once; over a relay that takes
 * 40-60 s, and the host's keep-alive request is queued behind that data, so vanilla's
 * server-side check (15 s, disconnect with "Timed out") kicks the guest although the link is
 * alive. Connections from a loopback address while a Hopline host session is running get a
 * longer grace. Loopback means a tunnel guest or a guest on the same PC; both are fine with it.
 */
object TunnelGuests {
    /** The keep-alive interval for a tunnel guest, in milliseconds. */
    const val GUEST_GRACE_MS = 60_000L

    /** True while a Hopline P2P host session is running ([dev.hopline.p2p.P2pHost.start]/[dev.hopline.p2p.P2pHost.stop]). */
    @Volatile
    var hosting: Boolean = false

    /**
     * The keep-alive interval to use for [remote]: [vanilla], or [GUEST_GRACE_MS] (or more, if
     * [vanilla] is already longer) when [remote] is a loopback address and a Hopline host is running.
     */
    @JvmStatic
    fun keepAliveMillis(remote: SocketAddress?, vanilla: Long): Long {
        if (!hosting || !isLoopback(remote)) return vanilla
        return maxOf(vanilla, GUEST_GRACE_MS)
    }

    /** True when [remote] is an [InetSocketAddress] on 127.0.0.0/8 or ::1. */
    @JvmStatic
    fun isLoopback(remote: SocketAddress?): Boolean {
        val address = (remote as? InetSocketAddress)?.address ?: return false
        if (address.isLoopbackAddress) return true
        val bytes = address.address
        if (bytes.size == 4) return bytes[0] == 127.toByte()
        // ::1 (the JVM's isLoopbackAddress already covers it; kept explicit for clarity)
        if (bytes.size != 16) return false
        for (i in 0 until 15) if (bytes[i] != 0.toByte()) return false
        return bytes[15] == 1.toByte()
    }
}
