package dev.hopline

import java.util.concurrent.ConcurrentHashMap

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
 *
 * The old PermaLAN 1.2.x names (`permalan.transports`, `permalan.host.transports`,
 * `permalan.ntfy.base`) still work when the matching `hopline.*` property is unset; each one
 * logs a deprecation warning once per launch.
 */
object DevFlags {
    const val GUEST_TRANSPORTS = "hopline.transports"
    const val HOST_TRANSPORTS = "hopline.host.transports"

    private const val LEGACY_GUEST_TRANSPORTS = "permalan.transports"
    private const val LEGACY_HOST_TRANSPORTS = "permalan.host.transports"

    private val deprecationWarned: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /**
     * The value of system property [newName]; when it is unset, the value of the old PermaLAN
     * 1.2.x name [oldName], with one deprecation warning per old name per launch.
     */
    fun prop(newName: String, oldName: String): String? {
        System.getProperty(newName)?.let { return it }
        val legacy = System.getProperty(oldName) ?: return null
        if (deprecationWarned.add(oldName)) {
            Hopline.LOG.warn("-D{} is deprecated; use -D{}", oldName, newName)
        }
        return legacy
    }

    /** The comma list in [property], or null when it is not set (= no restriction). */
    fun typeList(property: String): Set<String>? {
        val value = when (property) {
            GUEST_TRANSPORTS -> prop(GUEST_TRANSPORTS, LEGACY_GUEST_TRANSPORTS)
            HOST_TRANSPORTS -> prop(HOST_TRANSPORTS, LEGACY_HOST_TRANSPORTS)
            else -> System.getProperty(property)
        }
        return value
            ?.split(',')
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.toSet()
            ?.takeIf { it.isNotEmpty() }
    }
}
