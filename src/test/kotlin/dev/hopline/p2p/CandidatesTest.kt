package dev.hopline.p2p

import java.net.InetAddress
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CandidatesTest {
    private fun entry(
        iface: String,
        display: String?,
        ip: String,
        virtual: Boolean = false,
    ): Candidates.IfaceAddress = Candidates.IfaceAddress(iface, display, virtual, InetAddress.getByName(ip))

    @Test
    fun userPcKeepsOnlyPhysicalAdaptersAndCapsThem() {
        val entries = listOf(
            entry("Ethernet", "Intel(R) Ethernet Connection", "192.0.2.10"),
            entry("vEthernet (WSL)", "Hyper-V Virtual Ethernet Adapter", "172.20.0.1"),
            entry("vEthernet (Default Switch)", "Hyper-V Virtual Ethernet Adapter", "172.25.0.1"),
            entry("Tailscale", "Tailscale Tunnel", "100.101.102.103"),
            entry("CloudflareWARP", "Cloudflare WARP", "172.16.0.2"),
            entry("VirtualBox Host-Only Network", "VirtualBox Host-Only Ethernet Adapter", "192.168.56.1"),
            entry("Ethernet 2", null, "169.254.10.20"),
            entry("Wi-Fi", "Intel(R) Wi-Fi 6 AX201", "198.51.100.20"),
            entry("Ethernet", "Intel(R) Ethernet Connection", "2001:db8::10"),
            entry("Ethernet", "Intel(R) Ethernet Connection", "2001:db8::11"),
        )
        val kept = Candidates.selectAddresses(entries, InetAddress.getByName("192.0.2.10"))
        assertEquals(listOf("192.0.2.10", "198.51.100.20"), kept.local4.map { it.hostAddress })
        assertEquals(listOf(InetAddress.getByName("2001:db8::10")), kept.local6)
    }

    @Test
    fun userPcWithoutSecondPhysicalAdapterKeepsOneIpv4() {
        val entries = listOf(
            entry("Ethernet", "Intel(R) Ethernet Connection", "192.0.2.10"),
            entry("vEthernet (WSL)", "Hyper-V Virtual Ethernet Adapter", "172.20.0.1"),
            entry("vEthernet (Default Switch)", "Hyper-V Virtual Ethernet Adapter", "172.25.0.1"),
            entry("Tailscale", "Tailscale Tunnel", "100.101.102.103"),
            entry("CloudflareWARP", "Cloudflare WARP", "172.16.0.2"),
            entry("VirtualBox Host-Only Network", "VirtualBox Host-Only Ethernet Adapter", "192.168.56.1"),
            entry("Ethernet 2", null, "169.254.10.20"),
            entry("Ethernet", "Intel(R) Ethernet Connection", "2001:db8::10"),
            entry("Ethernet", "Intel(R) Ethernet Connection", "2001:db8::11"),
        )
        val kept = Candidates.selectAddresses(entries, InetAddress.getByName("192.0.2.10"))
        assertEquals(listOf("192.0.2.10"), kept.local4.map { it.hostAddress })
        assertEquals(listOf(InetAddress.getByName("2001:db8::10")), kept.local6)
    }

    @Test
    fun filtersByAddressEvenWithPlainAdapterNames() {
        val entries = listOf(
            entry("Ethernet 3", "Network Adapter", "169.254.1.2"),
            entry("Ethernet 3", "Network Adapter", "100.101.1.2"),
            entry("Ethernet 3", "Network Adapter", "100.127.255.254"),
            entry("Ethernet 3", "Network Adapter", "100.128.0.1"),
            entry("Ethernet 3", "Network Adapter", "192.0.2.10"),
        )
        val kept = Candidates.selectAddresses(entries, InetAddress.getByName("192.0.2.10"))
        assertEquals(listOf("192.0.2.10", "100.128.0.1"), kept.local4.map { it.hostAddress })
    }

    @Test
    fun skipsAdaptersFlaggedVirtualAndKeywordNames() {
        val entries = listOf(
            entry("Ethernet", "Intel(R) Ethernet", "192.0.2.10", virtual = true),
            entry("Ethernet 5", "Network Adapter", "192.0.2.11", virtual = true),
            entry("br-1234", "docker0", "198.51.100.30"),
            entry("wg0", "my-wireguard", "198.51.100.31"),
            entry("zt0", "ZeroTier One", "198.51.100.32"),
            entry("en0", "npcap loopback adapter", "198.51.100.33"),
            entry("Ethernet 6", "TP-Link Bluetooth PAN", "198.51.100.34"),
            entry("Wi-Fi", "Wi-Fi", "198.51.100.20"),
        )
        val kept = Candidates.selectAddresses(entries, null)
        assertEquals(listOf("198.51.100.20"), kept.local4.map { it.hostAddress })
        assertTrue(kept.local6.isEmpty())
    }

    @Test
    fun defaultRouteAddressComesFirst() {
        val entries = listOf(
            entry("Wi-Fi", "Wi-Fi", "198.51.100.20"),
            entry("Ethernet", "Ethernet", "192.0.2.10"),
            entry("Ethernet 7", "Ethernet", "198.51.100.21"),
        )
        val kept = Candidates.selectAddresses(entries, InetAddress.getByName("192.0.2.10"))
        assertEquals(listOf("192.0.2.10", "198.51.100.20"), kept.local4.map { it.hostAddress })
    }

    @Test
    fun withoutDefaultRouteKeepsOrderAndCap() {
        val entries = listOf(
            entry("Ethernet", "Ethernet", "192.0.2.10"),
            entry("Wi-Fi", "Wi-Fi", "198.51.100.20"),
            entry("Ethernet 7", "Ethernet", "198.51.100.21"),
        )
        val kept = Candidates.selectAddresses(entries, null)
        assertEquals(listOf("192.0.2.10", "198.51.100.20"), kept.local4.map { it.hostAddress })
        assertFalse(kept.local4.any { it.hostAddress == "198.51.100.21" })
    }

    @Test
    fun nonGlobalIpv6IsSkipped() {
        val entries = listOf(
            entry("Ethernet", "Ethernet", "fe80::1"),
            entry("Ethernet", "Ethernet", "fec0::1"),
            entry("Ethernet", "Ethernet", "fd00::1"),
            entry("Ethernet", "Ethernet", "2001:db8::10"),
            entry("Ethernet", "Ethernet", "2001:db8::11"),
        )
        val kept = Candidates.selectAddresses(entries, null)
        assertEquals(listOf(InetAddress.getByName("2001:db8::10")), kept.local6)
    }
}
