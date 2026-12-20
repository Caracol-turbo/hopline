package dev.hopline.host

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import dev.hopline.Hopline
import dev.hopline.invite.HopInvite
import dev.hopline.invite.HopInviteCodec
import dev.hopline.p2p.P2pHost
import dev.hopline.transport.HostTransports
import dev.hopline.api.transport.HostedRoute
import dev.hopline.transport.Transport
import dev.hopline.api.transport.HoplineTransport
import dev.hopline.api.transport.HoplineTransports
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Shares one running world: its LAN port reachable over LAN/UPnP ([HostTransports]) and P2P
 * ([P2pHost] without a cloud: join requests arrive through the relay and ntfy). At most one session.
 */
internal object HoplineHost {
    /** A world being shared. [server] identifies it; [transports] change as UPnP and P2P come up. */
    class Session internal constructor(
        val server: Any,
        val worldName: String,
        val roomId: String,
        val port: Int,
        internal val hostTransports: HostTransports,
    ) {
        @Volatile
        internal var p2pHost: P2pHost? = null

        @Volatile
        internal var p2pTransport: Transport? = null

        /** Set once an invite carrying the P2P offer was produced: from then on the relay must not move. */
        @Volatile
        internal var offerHandedOut: Boolean = false

        @Volatile
        var p2pFinished: Boolean = false
            internal set

        @Volatile
        internal var stopped = false

        /** True once the router (UPnP) answered or gave up. */
        @Volatile
        var upnpFinished: Boolean = false
            internal set

        /** Host sides of the registered [HoplineTransports], once each one started. */
        internal val hosted = CopyOnWriteArrayList<Pair<HoplineTransport, HostedRoute>>()

        /** True once every registered [HoplineTransport] started hosting or gave up. */
        @Volatile
        var providersFinished: Boolean = false
            internal set

        fun transports(): List<Transport> =
            hostTransports.current() + listOfNotNull(p2pTransport) + providerTransports()

        private fun providerTransports(): List<Transport> = hosted.flatMap { (provider, host) ->
            runCatching { host.addresses() }.getOrDefault(emptyList()).take(MAX_ADDRESSES_PER_PROVIDER)
                .map { Transport(provider.type, it) }
        }

        /** Whether [provider] is hosting this world with at least one invite address. */
        internal fun isHostedBy(provider: HoplineTransport): Boolean =
            hosted.any { it.first === provider && runCatching { it.second.addresses().isNotEmpty() }.getOrDefault(false) }

        /** The current `hop1:` code, or null while no transport is known yet. Reading it does not count as sharing it. */
        fun inviteCode(): String? {
            val t = transports()
            if (t.isEmpty()) return null
            return HopInviteCodec.encode(HopInvite(worldName, roomId, t))
        }

        /**
         * Call when the code leaves Hopline's hands (copied, or shown unmasked): from then on the P2P offer in it
         * must keep working, so the relay is no longer switched. Merely opening the invite screen does not count.
         */
        fun markInviteShared() {
            if (p2pTransport != null) offerHandedOut = true
        }
    }

    private val lock = Any()

    @Volatile
    private var session: Session? = null

    @JvmStatic
    fun current(): Session? = session

    /**
     * Starts sharing [server] (already open to LAN on [port]); returns the running session if it is
     * the same world. [worldDir] keeps the room id so the world's invite stays the same next time.
     */
    fun start(server: Any, worldName: String, worldDir: Path, port: Int, keyDir: Path): Session {
        synchronized(lock) {
            session?.let { if (it.server === server && it.port == port) return it }
        }
        stop()
        val room = roomIdFor(worldDir)
        val transports = HostTransports(port) { }
        val s = Session(server, worldName, room, port, transports)
        synchronized(lock) { session = s }
        transports.onUpnpFinished = { s.upnpFinished = true }
        transports.start()
        startProviders(s)
        Thread({
            val host = P2pHost(store = null, roomId = room, lanPort = port, keyFile = keyDir.resolve("p2p-key"), useUpnp = true)
            host.onRelayChanged = { s.p2pTransport = it }
            host.canSwitchRelay = { !s.offerHandedOut }
            val offer = try {
                host.start()
            } catch (e: Exception) {
                Hopline.LOG.warn("Failed to start P2P host: {}", e.message)
                null
            }
            if (s.stopped || offer == null) {
                host.stop()
            } else {
                s.p2pHost = host
                s.p2pTransport = offer
            }
            s.p2pFinished = true
            Hopline.LOG.info("Hopline: sharing '{}' ({} transport(s))", worldName, s.transports().size)
        }, "Hopline-Host-Start").apply { isDaemon = true }.start()
        return s
    }

    @JvmStatic
    fun stop() {
        val s = synchronized(lock) {
            val old = session
            session = null
            old
        } ?: return
        s.stopped = true
        try {
            s.p2pHost?.stop()
        } catch (e: Exception) {
            Hopline.LOG.warn("Hopline: P2P host stop failed: {}", e.message)
        }
        s.hostTransports.stop()
        for ((provider, host) in s.hosted) {
            try {
                host.close()
            } catch (e: Throwable) {
                Hopline.LOG.warn("Hopline: {} host stop failed: {}", provider.displayName, e.toString())
            }
        }
        s.hosted.clear()
        Hopline.LOG.info("Hopline: stopped sharing '{}'", s.worldName)
    }

    /** Starts the host side of every registered [HoplineTransport] the host transport flag allows. */
    private fun startProviders(s: Session) {
        val only = dev.hopline.DevFlags.typeList(dev.hopline.DevFlags.HOST_TRANSPORTS)
        val providers = HoplineTransports.all().filter { only == null || it.type in only }
        if (providers.isEmpty()) {
            s.providersFinished = true
            return
        }
        Thread({
            for (provider in providers) {
                val host = try {
                    provider.startHosting(s.port)
                } catch (e: Throwable) {
                    Hopline.LOG.warn("Hopline: {} could not host: {}", provider.displayName, e.toString())
                    null
                } ?: continue
                if (s.stopped) {
                    runCatching { host.close() }
                    continue
                }
                s.hosted.add(provider to host)
                // stop() may have run between the check and the add.
                if (s.stopped && s.hosted.remove(provider to host)) runCatching { host.close() }
            }
            s.providersFinished = true
        }, "Hopline-Providers-Start").apply { isDaemon = true }.start()
    }

    /** The world's room id from `<world>/hopline.json`, created on first use. */
    fun roomIdFor(worldDir: Path): String {
        val file = worldDir.resolve(ROOM_FILE)
        try {
            if (Files.isRegularFile(file)) {
                val obj = JsonParser.parseString(Files.readString(file)).asJsonObject
                val room = obj.get("room")?.asString
                if (room != null && runCatching { UUID.fromString(room) }.isSuccess) return room
            }
        } catch (e: Exception) {
            Hopline.LOG.warn("Hopline: unreadable {}, making a new room id: {}", ROOM_FILE, e.message)
        }
        val room = UUID.randomUUID().toString()
        try {
            val obj = JsonObject().apply { addProperty("room", room) }
            Files.writeString(file, obj.toString())
        } catch (e: Exception) {
            Hopline.LOG.warn("Hopline: could not save {}: {}", ROOM_FILE, e.message)
        }
        return room
    }

    const val ROOM_FILE = "hopline.json"

    /** Keeps invites under [dev.hopline.invite.HopInviteCodec]'s transport limit. */
    private const val MAX_ADDRESSES_PER_PROVIDER = 2
}
