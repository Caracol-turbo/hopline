package dev.hopline.client.status

import dev.hopline.compat.isOwner
import dev.hopline.p2p.P2pBridgePorts
import dev.hopline.p2p.P2pSessionStats
import net.minecraft.client.server.IntegratedServer
import net.minecraft.network.chat.Component
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.UUID

/** Builds the player rows of the status screen: each player's name, translated route and P2P latency. */
object StatusPlayers {
    private const val P2P_VIA = "p2p"

    /**
     * Lists the players in [server], the host included. [hostId] is the local player's profile id
     * (counts as the host even when ownership differs); [p2pStats] are the P2P host's session stats
     * for latency and path. Returns an empty list when the player list cannot be read.
     */
    @JvmStatic
    fun collect(server: IntegratedServer, hostId: UUID?, p2pStats: List<P2pSessionStats>): List<StatusPlayer> {
        return try {
            val p2pByName = p2pStats.filter { it.connected }.associateBy { it.peerName }
            // Copy to an array first: this runs on the render thread while the server thread may modify the list.
            server.playerList.players.toTypedArray().map { player ->
                val via = if (isOwner(server, player) || (hostId != null && player.uuid == hostId)) {
                    Component.translatable("hopline.status.via.local").string
                } else {
                    classifyVia(player.connection.remoteAddress)
                }
                val peer = if (via == P2P_VIA) p2pByName[player.gameProfile.name] else null
                val shownVia = when {
                    via != P2P_VIA -> via
                    peer?.pathKind == "relay" -> Component.translatable("hopline.status.via.p2p_relay").string
                    else -> Component.translatable("hopline.status.via.p2p_direct", pathLabel(peer?.pathKind)).string
                }
                StatusPlayer(name = player.gameProfile.name, route = shownVia, rttMs = peer?.rttMs)
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun classifyVia(remote: java.net.SocketAddress?): String {
        if (remote !is InetSocketAddress) {
            return Component.translatable("hopline.status.via.tunnel").string
        }
        val addr: InetAddress = remote.address ?: return Component.translatable("hopline.status.via.internet").string
        if (addr.isLoopbackAddress) {
            // Our own P2P bridge also reaches the server over loopback: tell it apart from other tunnels.
            return if (P2pBridgePorts.contains(remote.port)) {
                P2P_VIA
            } else {
                Component.translatable("hopline.status.via.tunnel").string
            }
        }
        if (addr is Inet4Address && isTailscaleIpv4(addr)) {
            return "Tailscale"
        }
        if (addr.isSiteLocalAddress || addr.isLinkLocalAddress || isIpv6Ula(addr)) {
            return "LAN"
        }
        return Component.translatable("hopline.status.via.internet").string
    }

    private fun isTailscaleIpv4(addr: Inet4Address): Boolean {
        val b = addr.address
        if (b.size != 4) return false
        val first = b[0].toInt() and 0xFF
        val second = b[1].toInt() and 0xFF
        return first == 100 && (second and 0xC0) == 64
    }

    private fun isIpv6Ula(addr: InetAddress): Boolean {
        if (addr !is Inet6Address) return false
        val b = addr.address
        return b.isNotEmpty() && (b[0].toInt() and 0xFE) == 0xFC
    }

    private fun pathLabel(kind: String?): String = when (kind) {
        "stun" -> "STUN"
        "upnp" -> "UPnP"
        "local6" -> "IPv6"
        "local4" -> "LAN"
        else -> "P2P"
    }
}
