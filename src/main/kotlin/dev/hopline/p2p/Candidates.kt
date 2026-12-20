package dev.hopline.p2p

import dev.hopline.Hopline
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.nio.channels.DatagramChannel

internal object Candidates {
    /** Adapter names (lowercased) of virtual adapters and tunnels that cannot carry a LAN game. */
    internal val VIRTUAL_ADAPTER_KEYWORDS = listOf(
        "vethernet", "hyper-v", "wsl", "virtualbox", "vmware", "docker", "vbox",
        "tailscale", "wireguard", "cloudflare", "warp", "zerotier", "hamachi",
        "tap-", "tun", "utun", "npcap", "loopback", "bluetooth",
    )

    /** At most this many LAN IPv4 addresses go into the offer, default-route address first. */
    internal const val MAX_LOCAL4 = 2

    /** At most this many global IPv6 addresses go into the offer. */
    internal const val MAX_LOCAL6 = 1

    /** IPv6 candidates first: they usually need no hole punching. */
    fun orderIpv6First(candidates: List<Candidate>): List<Candidate> =
        candidates.sortedBy { c ->
            if (c.kind == "local6" || c.endpoint.host.contains(':')) 0 else 1
        }

    val DEFAULT_STUN_SERVERS = listOf(
        Endpoint("stun.cloudflare.com", 3478),
        Endpoint("stun.l.google.com", 19302)
    )

    fun gather(channel: DatagramChannel, localPort: Int, upnp: Endpoint?): List<Candidate> =
        gather(channel, localPort, upnp, DEFAULT_STUN_SERVERS)

    fun gather(
        channel: DatagramChannel,
        localPort: Int,
        upnp: Endpoint?,
        stunServers: List<Endpoint>,
    ): List<Candidate> {
        val entries = mutableListOf<IfaceAddress>()

        try {
            val ifaces = NetworkInterface.getNetworkInterfaces()
            if (ifaces != null) {
                for (iface in ifaces) {
                    if (!iface.isUp || iface.isLoopback) continue
                    val display = try {
                        iface.displayName
                    } catch (_: Exception) {
                        null
                    }
                    val virtual = iface.isVirtual
                    for (addr in iface.inetAddresses) {
                        entries.add(IfaceAddress(iface.name, display, virtual, addr))
                    }
                }
            }
        } catch (e: Exception) {
            Hopline.LOG.warn("Failed to enumerate network interfaces: {}", e.message)
        }

        val kept = selectAddresses(entries, defaultRouteIpv4())
        val local6 = kept.local6.map { Endpoint(it.hostAddress.substringBefore('%'), localPort) }
        val local4 = kept.local4.map { Endpoint(it.hostAddress, localPort) }

        val nat = Stun.query(channel, stunServers)
        if (stunServers.size > 1) {
            val natKey = when {
                nat.mapped.isEmpty() -> "unknown"
                nat.mapped.map { it.port }.distinct().size > 1 -> "varies"
                else -> "consistent"
            }
            P2pDiagnostics.natMapping = natKey
            val verdict = when (natKey) {
                "unknown" -> "unknown (STUN failed)"
                "varies" -> "varies (symmetric NAT likely: direct P2P will probably fail)"
                else -> "consistent"
            }
            Hopline.LOG.info("P2P NAT mapping: {}", verdict)
        }
        return orderAndDedupe(local6 = local6, stun = nat.mapped, upnp = upnp, local4 = local4)
    }

    /** One interface address, as seen before any filtering; lets [selectAddresses] be tested without real interfaces. */
    internal data class IfaceAddress(
        val ifaceName: String,
        val displayName: String?,
        val isVirtual: Boolean,
        val address: InetAddress,
    )

    /** The LAN addresses kept for an offer: IPv4 (default-route address first) and IPv6, both already capped. */
    internal data class LocalAddresses(
        val local4: List<InetAddress>,
        val local6: List<InetAddress>,
    )

    /**
     * Picks the LAN addresses worth offering: skips virtual adapters and tunnels, link-local and
     * CGNAT IPv4, and keeps at most [MAX_LOCAL4] IPv4 (default-route one first) and [MAX_LOCAL6] IPv6.
     */
    internal fun selectAddresses(entries: List<IfaceAddress>, defaultRoute: InetAddress?): LocalAddresses {
        val local4 = mutableListOf<InetAddress>()
        val local6 = mutableListOf<InetAddress>()
        val seen4 = HashSet<String>()
        val seen6 = HashSet<String>()

        for (entry in entries) {
            if (entry.isVirtual || isVirtualAdapterName(entry.ifaceName, entry.displayName)) continue
            val addr = entry.address
            if (addr.isLoopbackAddress || addr.isAnyLocalAddress || addr.isLinkLocalAddress || addr.isMulticastAddress) {
                continue
            }
            when (addr) {
                is Inet6Address -> {
                    if (!addr.isSiteLocalAddress && !isUniqueLocalIpv6(addr)) {
                        val host = addr.hostAddress.substringBefore('%')
                        if (seen6.add(host)) local6.add(addr)
                    }
                }
                is Inet4Address -> {
                    if (!isLinkLocalIpv4(addr) && !isCgnatIpv4(addr)) {
                        if (seen4.add(addr.hostAddress)) local4.add(addr)
                    }
                }
                else -> Unit
            }
        }

        val routeHost = defaultRoute?.hostAddress
        val ordered4 = if (routeHost != null) {
            val preferred = local4.filter { it.hostAddress == routeHost }
            if (preferred.isEmpty()) local4 else preferred + local4.filter { it.hostAddress != routeHost }
        } else {
            local4
        }
        return LocalAddresses(local4 = ordered4.take(MAX_LOCAL4), local6 = local6.take(MAX_LOCAL6))
    }

    /** IPv4 address of the interface holding the default route; null when it cannot be determined. */
    internal fun defaultRouteIpv4(): InetAddress? = try {
        DatagramSocket().use { socket ->
            // A UDP connect only sets the destination: no packet is sent and the numeric address needs no DNS.
            socket.connect(InetAddress.getByName("192.0.2.1"), 9)
            socket.localAddress
        }
    } catch (_: Exception) {
        null
    }

    internal fun isVirtualAdapterName(ifaceName: String?, displayName: String?): Boolean {
        val names = listOfNotNull(ifaceName, displayName).joinToString(" ").lowercase()
        return VIRTUAL_ADAPTER_KEYWORDS.any { names.contains(it) }
    }

    private fun isLinkLocalIpv4(addr: Inet4Address): Boolean {
        val bytes = addr.address
        return bytes.size == 4 && (bytes[0].toInt() and 0xFF) == 169 && (bytes[1].toInt() and 0xFF) == 254
    }

    /** 100.64.0.0/10, carrier-grade NAT (used by Tailscale and some ISPs). */
    private fun isCgnatIpv4(addr: Inet4Address): Boolean {
        val bytes = addr.address
        return bytes.size == 4 && (bytes[0].toInt() and 0xFF) == 100 && (bytes[1].toInt() and 0xC0) == 64
    }

    fun formatKindCounts(candidates: List<Candidate>): String {
        val counts = LinkedHashMap<String, Int>()
        for (kind in KNOWN_KINDS) counts[kind] = 0
        for (c in candidates) counts[c.kind] = (counts[c.kind] ?: 0) + 1
        return counts.entries.joinToString(", ") { "${it.key}=${it.value}" }
    }

    private val KNOWN_KINDS = listOf("local4", "local6", "stun", "upnp")

    internal fun orderAndDedupe(
        local6: List<Endpoint>,
        stun: List<Endpoint>,
        upnp: Endpoint?,
        local4: List<Endpoint>
    ): List<Candidate> {
        val ordered = ArrayList<Candidate>(local6.size + stun.size + local4.size + 1)
        for (ep in local6) ordered.add(Candidate("local6", ep))
        for (ep in stun) ordered.add(Candidate("stun", ep))
        if (upnp != null) ordered.add(Candidate("upnp", upnp))
        for (ep in local4) ordered.add(Candidate("local4", ep))
        return ordered.distinctBy { it.endpoint }
    }

    private fun isUniqueLocalIpv6(addr: Inet6Address): Boolean {
        val bytes = addr.address
        return bytes.isNotEmpty() && (bytes[0].toInt() and 0xFE) == 0xFC
    }
}
