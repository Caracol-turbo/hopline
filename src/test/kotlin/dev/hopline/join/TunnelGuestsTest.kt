package dev.hopline.join

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketAddress

class TunnelGuestsTest {
    private val vanilla = 15_000L

    @AfterEach
    fun resetHosting() {
        TunnelGuests.hosting = false
    }

    private fun guest(vararg ip: Int) =
        InetSocketAddress(InetAddress.getByAddress(ByteArray(ip.size) { ip[it].toByte() }), 51234)

    private val loopback6: InetSocketAddress
        get() = InetSocketAddress(InetAddress.getByAddress(ByteArray(15) + byteArrayOf(1)), 51234)

    @Test
    fun `loopback guest while hosting gets 60 seconds`() {
        TunnelGuests.hosting = true
        assertEquals(60_000L, TunnelGuests.keepAliveMillis(guest(127, 0, 0, 1), vanilla))
        assertEquals(60_000L, TunnelGuests.keepAliveMillis(guest(127, 8, 9, 10), vanilla), "127.0.0.0/8 is loopback")
        assertEquals(60_000L, TunnelGuests.keepAliveMillis(loopback6, vanilla), "::1 is loopback")
    }

    @Test
    fun `never shortens a longer vanilla interval`() {
        TunnelGuests.hosting = true
        assertEquals(90_000L, TunnelGuests.keepAliveMillis(guest(127, 0, 0, 1), 90_000L))
    }

    @Test
    fun `non-loopback guest keeps vanilla even while hosting`() {
        TunnelGuests.hosting = true
        assertEquals(vanilla, TunnelGuests.keepAliveMillis(guest(192, 168, 1, 20), vanilla))
        assertEquals(vanilla, TunnelGuests.keepAliveMillis(guest(10, 0, 0, 5), vanilla))
    }

    @Test
    fun `loopback guest keeps vanilla when not hosting`() {
        TunnelGuests.hosting = false
        assertEquals(vanilla, TunnelGuests.keepAliveMillis(guest(127, 0, 0, 1), vanilla))
        assertEquals(vanilla, TunnelGuests.keepAliveMillis(loopback6, vanilla))
    }

    @Test
    fun `null and non-inet addresses keep vanilla`() {
        TunnelGuests.hosting = true
        assertEquals(vanilla, TunnelGuests.keepAliveMillis(null, vanilla))
        assertFalse(TunnelGuests.isLoopback(object : SocketAddress() {}))
    }

    @Test
    fun `isLoopback recognises the 127 range and ipv6 loopback only`() {
        assertTrue(TunnelGuests.isLoopback(guest(127, 0, 0, 1)))
        assertTrue(TunnelGuests.isLoopback(guest(127, 255, 255, 254)))
        assertTrue(TunnelGuests.isLoopback(loopback6))
        assertFalse(TunnelGuests.isLoopback(guest(192, 168, 1, 20)))
        assertFalse(TunnelGuests.isLoopback(null))
        assertFalse(TunnelGuests.isLoopback(InetSocketAddress.createUnresolved("127.0.0.1", 25565)))
    }
}
