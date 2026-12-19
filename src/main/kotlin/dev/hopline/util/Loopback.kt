package dev.hopline.util

import java.net.InetAddress

/**
 * Explicit IPv4 loopback (127.0.0.1).
 *
 * NeoForge starts the JVM with `-Djava.net.preferIPv6Addresses=system`, so
 * [InetAddress.getLoopbackAddress] can be `::1` while Minecraft is told to connect to
 * "127.0.0.1": sockets that must be reached on 127.0.0.1 (P2P local proxy, voice bridge)
 * bind and connect to [V4] instead.
 */
object Loopback {
    @JvmField
    val V4: InetAddress = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))
}
