package dev.hopline.transport

/**
 * One way to reach a host: `lan`/`tailscale`/`upnp` ("host:port", plain TCP) or `p2p` (an encoded
 * [dev.hopline.p2p.HostOffer]). Field names are part of PermaLAN's lease JSON and of `hop1:` invites:
 * do not rename them.
 */
data class Transport(val type: String, val addr: String)
