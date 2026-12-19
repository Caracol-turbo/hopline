package dev.hopline.util

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.TimeUnit

class LoopbackTest {

    @Test
    fun v4IsExplicitIpv4Loopback() {
        val previous = System.getProperty("java.net.preferIPv6Addresses")
        try {
            System.setProperty("java.net.preferIPv6Addresses", "true")
            assertTrue(Loopback.V4 is Inet4Address, "Loopback.V4 must be IPv4")
            assertEquals("127.0.0.1", Loopback.V4.hostAddress)
        } finally {
            restore(previous)
        }
    }

    @Test
    fun serverSocketBoundToV4AcceptsConnectionTo127001() {
        val previous = System.getProperty("java.net.preferIPv6Addresses")
        try {
            System.setProperty("java.net.preferIPv6Addresses", "true")
            ServerSocket(0, 50, Loopback.V4).use { server ->
                server.soTimeout = 5000
                var accepted: Socket? = null
                var failure: Throwable? = null
                val acceptor = Thread({
                    try {
                        accepted = server.accept()
                    } catch (t: Throwable) {
                        failure = t
                    }
                }, "LoopbackTest-Accept").apply { isDaemon = true }
                acceptor.start()
                Socket().use { client ->
                    client.connect(InetSocketAddress("127.0.0.1", server.localPort), 5000)
                    assertTrue(client.isConnected)
                }
                acceptor.join(TimeUnit.SECONDS.toMillis(5))
                failure?.let { throw AssertionError("accept failed", it) }
                assertNotNull(accepted, "the socket bound to Loopback.V4 must accept a connection to 127.0.0.1")
                accepted?.close()
            }
        } finally {
            restore(previous)
        }
    }

    private fun restore(previous: String?) {
        if (previous == null) {
            System.clearProperty("java.net.preferIPv6Addresses")
        } else {
            System.setProperty("java.net.preferIPv6Addresses", previous)
        }
    }
}
