package dev.hopline.join

import dev.hopline.DevFlags
import dev.hopline.Hopline
import dev.hopline.p2p.P2pClient
import dev.hopline.p2p.P2pSignal
import dev.hopline.p2p.SignalStore
import dev.hopline.api.transport.TransportStatus
import dev.hopline.transport.Transport
import dev.hopline.api.transport.HoplineTransports
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

/**
 * Finds a working path to a host from its published [Transport]s: direct TCP paths (lan, tailscale,
 * upnp) probed in parallel, then P2P (hole punching), then add-on routes ([HoplineTransports]),
 * then a P2P session through the public relay, then any other
 * type. Returns the address Minecraft should connect to; for a tunnel that is a local port.
 */
object TransportConnector {
    const val DEFAULT_PORT = 25565
    private const val DIRECT_PROBE_TIMEOUT_MS = 2_500L
    private const val TCP_PROBE_TIMEOUT_MS = 3_000
    const val P2P_CONNECT_TIMEOUT_MS = 15_000L
    private const val RELAY_PATH_KIND = "relay"
    val DIRECT_TRANSPORT_TYPES = setOf("lan", "tailscale", "upnp")

    /** Built-in transport types; other types are dialed only when an add-on registered them, else ignored. */
    private val KNOWN_TYPES = DIRECT_TRANSPORT_TYPES + "p2p"

    enum class Phase { DIRECT, P2P, OTHER }

    /**
     * Where to connect: [host]:[port], reached [via] a transport type. [p2p] owns Hopline's P2P tunnel
     * when set; [tunnel] owns a [HoplineTransports] tunnel when set.
     */
    data class Route(
        val host: String,
        val port: Int,
        val via: String,
        val p2p: P2pClient?,
        val tunnel: AutoCloseable? = null,
    ) {
        constructor(host: String, port: Int, via: String, p2p: P2pClient?) : this(host, port, via, p2p, null)

        /** What keeps this route open (the P2P client or the provider's tunnel), or null for a direct path. */
        val closeable: AutoCloseable? get() = tunnel ?: p2p

        /** Closes whatever keeps this route open. */
        fun close() {
            runCatching { tunnel?.close() }
            p2p?.close()
        }

        override fun toString(): String = "Route(via=$via)"
    }

    /** Invite entry types the host offered in the last join (for [dev.hopline.client.RouteHints]). */
    @Volatile
    internal var lastJoinOfferedTypes: Set<String> = emptySet()

    /** [DevFlags.GUEST_TRANSPORTS]: a guest only tries the listed transport types. */
    fun allowed(offered: List<Transport>): List<Transport> {
        // Built-in types plus whatever an installed add-on registered (HoplineTransports).
        val all = offered.filter { it.type in KNOWN_TYPES || HoplineTransports.forType(it.type) != null }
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
        onProvider: (displayName: String) -> Unit = {},
    ): Route? {
        val usable = allowed(transports)
        lastJoinOfferedTypes = transports.map { it.type }.toSet()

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

        // Phase 2 — P2P, with the add-on routes starting at the same time: a cold route
        // can need several seconds (relay config, pings, route) before it can connect, so it
        // gets that time while P2P runs. A direct P2P path wins and the provider attempts are
        // dropped; a P2P session that only reached the host through the relay is kept as the
        // fallback until the providers have had their full time.
        val attempts = startProviderAttempts(usable, isCancelled)
        var relayRoute: Route? = null
        for (t in usable) {
            if (t.type != P2pSignal.TRANSPORT_TYPE) continue
            if (isCancelled()) {
                attempts.dropAll()
                return null
            }
            onPhase(Phase.P2P)
            val client = P2pClient(store = store, roomId = roomId, offer = t, peerName = peerName)
            onP2pClient(client)
            val localPort = client.connect(P2P_CONNECT_TIMEOUT_MS)
            onP2pClient(null)
            if (isCancelled() || localPort == null) {
                client.close()
                continue
            }
            val route = Route("127.0.0.1", localPort, t.type, client)
            if (attempts.isEmpty() || client.stats()?.pathKind != RELAY_PATH_KIND) {
                if (attempts.isNotEmpty()) Hopline.LOG.info("Join: P2P is direct; dropping the add-on route attempts")
                attempts.dropAll()
                return route
            }
            Hopline.LOG.info("Join: P2P runs through the relay; waiting for the add-on routes first")
            relayRoute = route
            break
        }

        // Phase 3 — add-on routes, already connecting since phase 2.
        for ((i, a) in attempts.withIndex()) {
            onPhase(Phase.OTHER)
            onProvider(a.provider.displayName)
            while (!a.result.isDone && !isCancelled()) {
                runCatching { a.result.get(100, TimeUnit.MILLISECONDS) }
            }
            if (isCancelled()) {
                attempts.dropAll()
                relayRoute?.close()
                return null
            }
            val tunnel = runCatching { a.result.getNow(null) }.getOrNull() ?: continue
            attempts.filterIndexed { j, _ -> j != i }.dropAll()
            relayRoute?.close()
            Hopline.LOG.info("Join: connected through {} after {} ms", a.provider.displayName, System.currentTimeMillis() - a.startedAt)
            return Route("127.0.0.1", tunnel.localPort, a.transport.type, null, tunnel)
        }
        if (relayRoute != null && attempts.isNotEmpty()) Hopline.LOG.info("Join: no add-on route connected; using the P2P relay")
        relayRoute?.let { return it }

        // Phase 4 — other transport types (plain host:port), one by one.
        for (t in usable) {
            if (t.type == P2pSignal.TRANSPORT_TYPE || t.type in DIRECT_TRANSPORT_TYPES) continue
            if (HoplineTransports.forType(t.type) != null) continue
            if (isCancelled()) return null
            onPhase(Phase.OTHER)
            val hp = probe(t) ?: continue
            return Route(hp.first, hp.second, t.type, null)
        }
        return null
    }

    /** The 1.0 signature, kept so mods compiled against it (PermaLAN 1.3.0) still link. */
    fun connect(
        transports: List<Transport>,
        store: SignalStore?,
        roomId: String,
        peerName: String?,
        isCancelled: () -> Boolean,
        onPhase: (Phase) -> Unit,
        onP2pClient: (P2pClient?) -> Unit,
    ): Route? = connect(transports, store, roomId, peerName, isCancelled, onPhase, onP2pClient, onProvider = {})

    /** A provider transport connecting in the background. */
    private class ProviderAttempt(
        val transport: Transport,
        val provider: dev.hopline.api.transport.HoplineTransport,
        val result: CompletableFuture<dev.hopline.api.transport.RouteTunnel?>,
        val abandoned: java.util.concurrent.atomic.AtomicBoolean,
        val startedAt: Long,
    )

    /** Starts every offered provider transport that is available here, each on its own thread. */
    private fun startProviderAttempts(usable: List<Transport>, isCancelled: () -> Boolean): List<ProviderAttempt> =
        usable.mapNotNull { t ->
            val provider = HoplineTransports.forType(t.type) ?: return@mapNotNull null
            val ready = runCatching { provider.status().state != TransportStatus.State.UNAVAILABLE }.getOrDefault(false)
            if (!ready) {
                Hopline.LOG.info("Join: {} offered but not available here", provider.displayName)
                return@mapNotNull null
            }
            val abandoned = java.util.concurrent.atomic.AtomicBoolean(false)
            val result = CompletableFuture<dev.hopline.api.transport.RouteTunnel?>()
            Thread({
                val tunnel = try {
                    provider.connect(t.addr, provider.joinBudgetMs) { isCancelled() || abandoned.get() }
                } catch (e: Throwable) {
                    Hopline.LOG.warn("Join: {} failed: {}", provider.displayName, e.toString())
                    null
                }
                result.complete(tunnel)
            }, "Hopline-Join-${provider.type}").apply { isDaemon = true }.start()
            Hopline.LOG.info("Join: {} connecting alongside P2P", provider.displayName)
            ProviderAttempt(t, provider, result, abandoned, System.currentTimeMillis())
        }

    /** Stops these attempts; a tunnel that still arrives is closed. */
    private fun List<ProviderAttempt>.dropAll() = forEach { a ->
        a.abandoned.set(true)
        a.result.thenAccept { tunnel -> runCatching { tunnel?.close() } }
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
