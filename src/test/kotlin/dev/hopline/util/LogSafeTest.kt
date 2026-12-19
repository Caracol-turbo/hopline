package dev.hopline.util

import java.net.InetSocketAddress
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class LogSafeTest {

    @Test
    fun `public IPv4 keeps the first two octets`() {
        assertEquals("203.0.x.x", LogSafe.addr("203.0.113.45"))
        assertEquals("203.0.x.x:4321", LogSafe.addr("203.0.113.45", 4321))
        assertEquals("100.64.x.x", LogSafe.addr("100.64.1.2"))
    }

    @Test
    fun `public IPv6 keeps the first two groups`() {
        assertEquals("2001:db8:…", LogSafe.addr("2001:db8:1::2"))
        assertEquals("2606:4700:…", LogSafe.addr("2606:4700:3033::ac43:abcd"))
        assertEquals("[2001:db8:…]:1234", LogSafe.addr("2001:db8::1", 1234))
    }

    @Test
    fun `loopback and localhost stay unchanged`() {
        assertEquals("127.0.0.1", LogSafe.addr("127.0.0.1"))
        assertEquals("127.0.0.1:25565", LogSafe.addr("127.0.0.1", 25565))
        assertEquals("127.1.2.3", LogSafe.addr("127.1.2.3"))
        assertEquals("::1", LogSafe.addr("::1"))
        assertEquals("::1", LogSafe.addr("0:0:0:0:0:0:0:1"))
        assertEquals("[::1]:25565", LogSafe.addr("::1", 25565))
        assertEquals("localhost", LogSafe.addr("localhost"))
        assertEquals("localhost:25565", LogSafe.addr("localhost", 25565))
    }

    @Test
    fun `LAN private ranges become lan`() {
        assertEquals("lan", LogSafe.addr("10.1.2.3"))
        assertEquals("lan", LogSafe.addr("172.16.0.1"))
        assertEquals("lan", LogSafe.addr("172.31.255.254"))
        assertEquals("lan", LogSafe.addr("192.168.1.10"))
        assertEquals("lan:25565", LogSafe.addr("192.168.1.10", 25565))
        assertEquals("lan", LogSafe.addr("fd12:3456:789a::1"))
        assertEquals("lan", LogSafe.addr("fc00::1"))
        assertEquals("lan", LogSafe.addr("fe80::1%eth0"))
        // 172.15 and 172.32 are public, not private.
        assertEquals("172.15.x.x", LogSafe.addr("172.15.0.1"))
        assertEquals("172.32.x.x", LogSafe.addr("172.32.0.1"))
    }

    @Test
    fun `hostnames are kept`() {
        assertEquals("stun.cloudflare.com", LogSafe.addr("stun.cloudflare.com"))
        assertEquals("euc1.relay.example:443", LogSafe.addr("euc1.relay.example", 443))
        assertEquals("IP hidden", LogSafe.addr("IP hidden"))
    }

    @Test
    fun `socket addresses are masked with their port`() {
        assertEquals("203.0.x.x:5555", LogSafe.addr(InetSocketAddress("203.0.113.45", 5555)))
        assertEquals("lan:5555", LogSafe.addr(InetSocketAddress("192.168.1.10", 5555)))
        assertEquals("127.0.0.1:5555", LogSafe.addr(InetSocketAddress("127.0.0.1", 5555)))
        assertEquals("203.0.x.x:5555", LogSafe.addr(InetSocketAddress.createUnresolved("203.0.113.45", 5555)))
    }

    @Test
    fun `brackets and null are handled`() {
        assertEquals("2001:db8:…", LogSafe.addr("[2001:db8::1]"))
        assertEquals("?", LogSafe.addr(null as String?))
        assertEquals("?", LogSafe.addr(null as java.net.SocketAddress?))
        assertEquals("?:80", LogSafe.addr(null as String?, 80))
    }
}
