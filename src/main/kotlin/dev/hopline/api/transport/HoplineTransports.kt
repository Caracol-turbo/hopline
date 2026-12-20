package dev.hopline.api.transport

import dev.hopline.HookRegistration
import java.util.concurrent.CopyOnWriteArrayList

/*
 * Hopline transport API, version [HoplineTransports.API_VERSION].
 *
 * Lets another mod add a way to reach a host (an "extra route" provided by an add-on) to
 * Hopline's invite, join and status flow. Nothing here uses Minecraft classes, so an add-on built
 * against it runs on every Minecraft version and loader Hopline supports. Texts are translation
 * keys the add-on ships in its own assets. Within one API version changes are additive only.
 */

/**
 * A way to reach a host. Register it once at client init with [HoplineTransports.register].
 *
 * Hosting: when a world is shared, Hopline calls [startHosting] and adds the [HostedRoute]'s
 * addresses to the invite as entries of [type]. Joining: when an invite has entries of [type],
 * Hopline calls [connect] alongside its own P2P attempt. A direct P2P path wins and the attempt is
 * cancelled; a P2P session that only reached the host through a relay waits up to [joinBudgetMs]
 * for this route and uses it when it connects.
 */
interface HoplineTransport {
    /** The invite entry type: `[a-z0-9-]`, 1 to 32 characters, not one of [HoplineTransports.BUILT_IN_TYPES]. */
    val type: String

    /** Name for the status screen and the join screen, e.g. "Example Net". */
    val displayName: String

    /** Whole budget of a join attempt, counted from the start of Hopline's P2P phase. */
    val joinBudgetMs: Long get() = DEFAULT_JOIN_BUDGET_MS

    /** Whether the route can work right now. Called on the render thread: keep it cheap. */
    fun status(): TransportStatus

    /**
     * The world is open to LAN on [port] and being shared. Returns the host side for this world, or
     * null when the route cannot host right now. Called on a background thread.
     */
    fun startHosting(port: Int): HostedRoute?

    /**
     * Opens a path to the host at [addr] (an invite entry of this [type]). Blocks for at most
     * [timeoutMs] and returns soon after [isCancelled] turns true. Called on a background thread.
     * Returns null when the host could not be reached.
     */
    fun connect(addr: String, timeoutMs: Long, isCancelled: () -> Boolean): RouteTunnel?

    /**
     * The session runs over a slow relay (see [SlowRelayContext]): what to tell the player, or null
     * to say nothing. Called off the render thread, at most once per session and side.
     */
    fun slowRelayAdvice(ctx: SlowRelayContext): RouteAdvice? = null

    companion object {
        const val DEFAULT_JOIN_BUDGET_MS = 25_000L
    }
}

/** The host side of a [HoplineTransport] for one shared world. */
interface HostedRoute : AutoCloseable {
    /** The invite addresses right now (at most two are used); may be empty while the route gets ready. Cheap; any thread. */
    fun addresses(): List<String>

    override fun close()
}

/** A guest's open path to the host: Minecraft connects to `127.0.0.1:`[localPort]. */
interface RouteTunnel : AutoCloseable {
    val localPort: Int

    /** Shown in chat a few seconds after the world loads, e.g. "Connected through Example Net (direct) · 12 ms"; null for nothing. */
    fun summary(): Text? = null

    override fun close()
}

/** A translatable text: [key] from the add-on's lang files, with plain-text [args]. */
data class Text(val key: String, val args: List<String> = emptyList()) {
    constructor(key: String, vararg args: Any) : this(key, args.map { it.toString() })
}

/**
 * What a route can do right now. [detail] replaces the generic "not available" on the status
 * screen, e.g. "Example Net is not running".
 */
data class TransportStatus(val state: State, val detail: Text? = null) {
    enum class State { READY, STARTING, UNAVAILABLE }

    /** Same with a bare translation key for [detail]. */
    constructor(state: State, detailKey: String?) : this(state, detailKey?.let { Text(it) })
}

/**
 * A session runs over a slow relay: n0's public relay, or an own relay that reports rate limiting,
 * has been throttled for over 10 s, or keeps a round trip above 400 ms.
 */
data class SlowRelayContext(
    val side: Side,
    /** Guest: whether the host offered this route in the invite. Host: null (it cannot know). */
    val peerOffered: Boolean?,
    /** Host: the players on the slow relay. Guest: empty. */
    val slowPlayers: List<String>,
) {
    enum class Side { HOST, GUEST }
}

/**
 * Advice for a slow relay. Hopline shows it once per session (guest: a toast and a chat line;
 * host: a section of the status screen and a chat line), with "Don't show again" stored per route
 * type. [logOnly] writes [body]'s key to the log instead (e.g. the route was usable on both sides
 * and still failed).
 */
data class RouteAdvice(val title: Text, val body: Text, val logOnly: Boolean = false)

/** The registry of [HoplineTransport]s. */
object HoplineTransports {
    /** Version of this API; an add-on checks it is at least the version it was built for. */
    @JvmField
    val API_VERSION: Int = 1

    /** Types Hopline itself uses or ignores in invites and leases. */
    @JvmField
    val BUILT_IN_TYPES: Set<String> = setOf("lan", "tailscale", "upnp", "p2p", "e4mc")
    private val TYPE_PATTERN = Regex("[a-z0-9-]{1,32}")
    private val transports = CopyOnWriteArrayList<HoplineTransport>()

    /**
     * Adds [transport]. Throws [IllegalArgumentException] when its type is malformed, built in, or
     * already registered. Closing the returned registration removes it.
     */
    @JvmStatic
    fun register(transport: HoplineTransport): HookRegistration {
        val type = transport.type
        require(TYPE_PATTERN.matches(type)) { "Transport type '$type' must match [a-z0-9-]{1,32}" }
        require(type !in BUILT_IN_TYPES) { "Transport type '$type' is built into Hopline" }
        synchronized(transports) {
            require(transports.none { it.type == type }) { "Transport type '$type' is already registered" }
            transports.add(transport)
        }
        return HookRegistration { transports.remove(transport) }
    }

    /** Registered transports, in registration order. */
    @JvmStatic
    fun all(): List<HoplineTransport> = transports.toList()

    /** The transport for invite entries of [type], or null. */
    @JvmStatic
    fun forType(type: String): HoplineTransport? = transports.firstOrNull { it.type == type }
}
