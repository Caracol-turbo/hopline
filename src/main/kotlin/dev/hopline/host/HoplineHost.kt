package dev.hopline.host

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import dev.hopline.Hopline
import dev.hopline.invite.HopInvite
import dev.hopline.invite.HopInviteCodec
import dev.hopline.p2p.P2pHost
import dev.hopline.transport.HostTransports
import dev.hopline.transport.Transport
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID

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

        fun transports(): List<Transport> = hostTransports.current() + listOfNotNull(p2pTransport)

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
        Hopline.LOG.info("Hopline: stopped sharing '{}'", s.worldName)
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
}
