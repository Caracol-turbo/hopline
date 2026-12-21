package dev.hopline.join

import dev.hopline.DevFlags
import dev.hopline.Hopline
import dev.hopline.p2p.P2pClient
import dev.hopline.p2p.P2pSignal
import dev.hopline.p2p.SignalStore
import dev.hopline.transport.Transport
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

/**
 * Finds a working path to a host from its published [Transport]s: direct TCP paths (lan, tailscale,
 * upnp) probed in parallel, then P2P (hole punching with relay fallback), then any other type.
 * Returns the address Minecraft should connect to; for P2P that is a local port of the tunnel.
 */
object TransportConnector {
    const val DEFAULT_PORT = 25565
    private const val DIRECT_PROBE_TIMEOUT_MS = 2_500L
    private const val TCP_PROBE_TIMEOUT_MS = 3_000
    const val P2P_CONNECT_TIMEOUT_MS = 15_000L
    val DIRECT_TRANSPORT_TYPES = setOf("lan", "tailscale", "upnp")

    /** Transport types this version can dial; anything else (e.g. from old leases) is ignored. */
    private val KNOWN_TYPES = DIRECT_TRANSPORT_TYPES + "p2p"

    enum class Phase { DIRECT, P2P, OTHER }

    /** Where to connect: [host]:[port], reached [via] a transport type; [p2p] owns the tunnel when set. */
    data class Route(val host: String, val port: Int, val via: String, val p2p: P2pClient?) {
        override fun toString(): String = "Route(via=$via)"
    }

    /** [DevFlags.GUEST_TRANSPORTS]: a guest only tries the listed transport types. */
    fun allowed(offered: List<Transport>): List<Transport> {
        val all = offered.filter { it.type in KNOWN_TYPES }
        val only = DevFlags.typeList(DevFlags.GUEST_TRANSPORTS) ?: return all
        val kept = all.filter { it.type in only }
        Hopline.LOG.warn("Join: only trying transports {} ({} of {} offered)", only, kept.size, all.size)
        return kept
    }

    /**
     * Tries [transports] in order of speed. [store] and [roomId] are the P2P signaling channel (see
     * [P2pClient]); [onP2pClient] gets the client while it connects (so a cancel can close it) and null
     * after. Blocks: call it off the render thread. Returns null when nothing answered or [isCancelled].
     */
    fun connect(
        transports: List<Transport>,
        store: SignalStore?,
        roomId: String,
        peerName: String?,
        isCancelled: () -> Boolean,
        onPhase: (Phase) -> Unit = {},
        onP2pClient: (P2pClient?) -> Unit = {},
    ): Route? {
        val usable = allowed(transports)

        // Phase 1 — direct paths probed in parallel; the first in the host's preference order wins.
        val direct = usable.filter { it.type in DIRECT_TRANSPORT_TYPES }
        if (direct.isNotEmpty()) {
            onPhase(Phase.DIRECT)
            val probes = direct.map { t -> t to CompletableFuture.supplyAsync { probe(t) } }
            try {
                CompletableFuture.allOf(*probes.map { it.second }.toTypedArray())
                    .get(DIRECT_PROBE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            } catch (_: Exception) {
                // Not all probes answered in time; use the ones that did.
            }
            if (isCancelled()) return null
            val winner = probes.firstNotNullOfOrNull { (t, f) -> runCatching { f.getNow(null) }.getOrNull()?.let { t to it } }
            if (winner != null) {
                Hopline.LOG.info("Join: direct path ok via {}", winner.first.type)
                return Route(winner.second.first, winner.second.second, winner.first.type, null)
            }
            Hopline.LOG.info("Join: no direct path (lan/tailscale/upnp) answered in 2.5 s")
        }

        // Phase 2 — P2P.
        for (t in usable) {
            if (t.type != P2pSignal.TRANSPORT_TYPE) continue
            if (isCancelled()) return null
            onPhase(Phase.P2P)
            val client = P2pClient(store = store, roomId = roomId, offer = t, peerName = peerName)
            onP2pClient(client)
            val localPort = client.connect(P2P_CONNECT_TIMEOUT_MS)
            onP2pClient(null)
            if (isCancelled() || localPort == null) {
                client.close()
                continue
            }
            return Route("127.0.0.1", localPort, t.type, client)
        }

        // Phase 3 — other transport types (plain host:port), one by one.
        for (t in usable) {
            if (t.type == P2pSignal.TRANSPORT_TYPE || t.type in DIRECT_TRANSPORT_TYPES) continue
            if (isCancelled()) return null
            onPhase(Phase.OTHER)
            val hp = probe(t) ?: continue
            return Route(hp.first, hp.second, t.type, null)
        }
        return null
    }

    private fun probe(t: Transport): Pair<String, Int>? {
        val hp = parseHostPort(t.addr, DEFAULT_PORT) ?: return null
        return try {
            Socket().use { it.connect(InetSocketAddress(hp.first, hp.second), TCP_PROBE_TIMEOUT_MS) }
            hp
        } catch (_: Exception) {
            null
        }
    }

    /** "host", "host:port", "[v6]" or "[v6]:port"; null when malformed. */
    fun parseHostPort(raw: String, defaultPort: Int): Pair<String, Int>? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val host: String
        val port: Int
        if (trimmed.startsWith("[")) {
            val closeIdx = trimmed.indexOf(']')
            if (closeIdx <= 1) return null
            host = trimmed.substring(1, closeIdx)
            val rest = trimmed.substring(closeIdx + 1)
            port = when {
                rest.isEmpty() -> defaultPort
                rest.startsWith(":") -> rest.substring(1).toIntOrNull() ?: return null
                else -> return null
            }
        } else {
            val colonIdx = trimmed.lastIndexOf(':')
            if (colonIdx >= 0 && trimmed.indexOf(':') == colonIdx) {
                host = trimmed.substring(0, colonIdx)
                port = trimmed.substring(colonIdx + 1).toIntOrNull() ?: return null
            } else {
                host = trimmed
                port = defaultPort
            }
        }
        if (host.isBlank() || port !in 1..65535) return null
        return host to port
    }
}
