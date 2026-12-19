package dev.hopline.join

import dev.hopline.p2p.P2pClient

/**
 * The P2P tunnel the player is connected through (at most one). Closed when the player leaves the
 * world, or when a connection through it never reached a world within [NEVER_JOINED_MS].
 */
object ActiveTunnel {
    private const val NEVER_JOINED_MS = 60_000L
    private val lock = Any()
    private var client: P2pClient? = null
    private var since = 0L
    private var reachedWorld = false

    /** Makes [p2p] the active tunnel, closing the previous one. */
    @JvmStatic
    fun set(p2p: P2pClient) {
        val prev = synchronized(lock) {
            val old = client
            client = p2p
            since = System.currentTimeMillis()
            reachedWorld = false
            old
        }
        if (prev !== p2p) prev?.close()
    }

    @JvmStatic
    fun current(): P2pClient? = synchronized(lock) { client }

    @JvmStatic
    fun close() {
        val prev = synchronized(lock) {
            val old = client
            client = null
            old
        }
        prev?.close()
    }

    /** Called every client tick with whether a world is loaded. */
    @JvmStatic
    fun tick(inWorld: Boolean) {
        val stale = synchronized(lock) {
            if (client == null) return
            if (inWorld) {
                reachedWorld = true
                false
            } else {
                reachedWorld || System.currentTimeMillis() - since > NEVER_JOINED_MS
            }
        }
        if (stale) close()
    }

    /** Closes the tunnel if no world is loaded (e.g. when the Multiplayer screen opens again). */
    @JvmStatic
    fun closeIfDisconnected(inWorld: Boolean) {
        if (!inWorld && synchronized(lock) { reachedWorld }) close()
    }
}
