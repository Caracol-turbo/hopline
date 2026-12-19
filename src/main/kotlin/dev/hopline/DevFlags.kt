package dev.hopline

/**
 * Java system properties (`-Dname=value` in the launcher's JVM arguments) for testing and for
 * unusual networks. None is needed for normal play; each one is logged when it takes effect.
 *
 * - `hopline.transports=upnp,p2p`: a joining guest only tries these transport types.
 * - `hopline.host.transports=p2p`: a host only publishes these transport types.
 * - `hopline.ntfy.base=https://ntfy.example.org`: own ntfy server for P2P signaling.
 * - `hopline.relays=https://relay.example.org`: own relay list (comma-separated), or `off`.
 * - `hopline.relay.token=...`: access token for the relays given in `hopline.relays`.
 * - `hopline.p2p.relayOnly=true`: a guest skips hole punching and uses the relay path.
 */
object DevFlags {
    const val GUEST_TRANSPORTS = "hopline.transports"
    const val HOST_TRANSPORTS = "hopline.host.transports"

    /** The comma list in [property], or null when it is not set (= no restriction). */
    fun typeList(property: String): Set<String>? =
        System.getProperty(property)
            ?.split(',')
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.toSet()
            ?.takeIf { it.isNotEmpty() }
}
