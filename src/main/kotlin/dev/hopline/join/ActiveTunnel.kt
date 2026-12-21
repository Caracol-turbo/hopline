package dev.hopline.join

import dev.hopline.p2p.P2pClient

/**
 * The tunnel the player is connected through (at most one): Hopline's P2P client or a tunnel from a
 * `HoplineTransport`. Closed when the player leaves the
 * world, or when a connection through it never reached a world within [NEVER_JOINED_MS].
 */
object ActiveTunnel {
    private const val NEVER_JOINED_MS = 60_000L
    private val lock = Any()
    private var client: AutoCloseable? = null
    private var since = 0L
    private var reachedWorld = false
    private var justJoined: AutoCloseable? = null

    /** Makes [p2p] the active tunnel, closing the previous one. */
    @JvmStatic
    fun set(p2p: P2pClient) = set(p2p as AutoCloseable)

    /** Makes [p2p] (a P2P client or a provider's tunnel) the active tunnel, closing the previous one. */
    @JvmStatic
    fun set(p2p: AutoCloseable) {
        val prev = synchronized(lock) {
            val old = client
            client = p2p
            since = System.currentTimeMillis()
            reachedWorld = false
            old
        }
        if (prev !== p2p) runCatching { prev?.close() }
    }

    @JvmStatic
    fun current(): P2pClient? = synchronized(lock) { client as? P2pClient }

    @JvmStatic
    fun close() {
        val prev = synchronized(lock) {
            val old = client
            client = null
            old
        }
        runCatching { prev?.close() }
    }

    /** Called every client tick with whether a world is loaded. */
    @JvmStatic
    fun tick(inWorld: Boolean) {
        val stale = synchronized(lock) {
            if (client == null) return
            if (inWorld) {
                if (!reachedWorld) justJoined = client
                reachedWorld = true
                false
            } else {
                reachedWorld || System.currentTimeMillis() - since > NEVER_JOINED_MS
            }
        }
        if (stale) close()
    }

    /** The tunnel whose world just loaded, once; null otherwise. */
    @JvmStatic
    fun takeJustJoined(): AutoCloseable? = synchronized(lock) { justJoined.also { justJoined = null } }

    /** Closes the tunnel if no world is loaded (e.g. when the Multiplayer screen opens again). */
    @JvmStatic
    fun closeIfDisconnected(inWorld: Boolean) {
        if (!inWorld && synchronized(lock) { reachedWorld }) close()
    }
}
