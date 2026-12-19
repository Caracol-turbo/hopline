package dev.hopline.util

import java.net.InetSocketAddress
import java.net.SocketAddress

/**
 * Masks addresses before they reach a log line: other players' IPs must never appear in logs.
 *
 * - IPv4 `203.0.113.45` becomes `203.0.x.x` (the first two octets only identify the network).
 * - IPv6 `2001:db8:1::2` becomes `2001:db8:…` (the first two groups).
 * - Loopback (`127.x.x.x`, `::1`, `localhost`) stays unchanged: it names no real peer.
 * - LAN private ranges (10/8, 172.16/12, 192.168/16, fc00::/7, fe80::/10) become `lan`.
 * - Hostnames that are not IP literals stay unchanged.
 * - Ports, when given, are kept.
 */
object LogSafe {

    /** Masks a socket address (as received by a channel or a connection). */
    @JvmStatic
    fun addr(a: SocketAddress?): String {
        if (a == null) return "?"
        if (a is InetSocketAddress) {
            val host = a.address?.hostAddress ?: a.hostString
            return addr(host, if (a.port >= 0) a.port else null)
        }
        return a.toString()
    }

    /** Masks a host or IP literal, keeping [port] when given. */
    @JvmStatic
    @JvmOverloads
    fun addr(host: String?, port: Int? = null): String {
        if (host.isNullOrBlank()) return if (port != null) "?:$port" else "?"
        val cleaned = host.trim().removePrefix("/")
        val literal = if (cleaned.startsWith("[") && cleaned.endsWith("]")) {
            cleaned.substring(1, cleaned.length - 1)
        } else {
            cleaned
        }
        val zoneStripped = literal.substringBefore('%')

        val ipv4 = parseIpv4(zoneStripped)
        if (ipv4 != null) {
            val text = when {
                ipv4[0] == 127 -> zoneStripped // loopback
                ipv4[0] == 10 -> "lan"
                ipv4[0] == 172 && ipv4[1] in 16..31 -> "lan"
                ipv4[0] == 192 && ipv4[1] == 168 -> "lan"
                else -> "${ipv4[0]}.${ipv4[1]}.x.x"
            }
            return withPort(text, port)
        }

        val ipv6 = parseIpv6(zoneStripped)
        if (ipv6 != null) {
            val text = when {
                ipv6.slice(0 until 7).all { it == 0 } && ipv6[7] == 1 -> "::1" // loopback
                (ipv6[0] and 0xFE00) == 0xFC00 -> "lan" // fc00::/7 unique local
                (ipv6[0] and 0xFFC0) == 0xFE80 -> "lan" // fe80::/10 link local
                else -> "${hexGroup(ipv6[0])}:${hexGroup(ipv6[1])}:…"
            }
            return withPort(text, port)
        }

        // A hostname (localhost, a relay or a STUN server): not an IP, so nothing to mask.
        return withPort(literal, port)
    }

    private fun withPort(host: String, port: Int?): String {
        if (port == null) return host
        return if (host.contains(':')) "[$host]:$port" else "$host:$port"
    }

    private fun hexGroup(value: Int): String = Integer.toHexString(value)

    private fun parseIpv4(s: String): IntArray? {
        val parts = s.split('.')
        if (parts.size != 4) return null
        val out = IntArray(4)
        for (i in 0 until 4) {
            val p = parts[i]
            if (p.isEmpty() || p.length > 3 || !p.all { it in '0'..'9' }) return null
            val n = p.toInt()
            if (n > 255) return null
            out[i] = n
        }
        return out
    }

    private fun parseIpv6(s: String): IntArray? {
        if (!s.contains(':')) return null
        val compressed = s.indexOf("::")
        if (compressed >= 0 && s.indexOf("::", compressed + 2) >= 0) return null
        val left = if (compressed >= 0) s.substring(0, compressed) else s
        val right = if (compressed >= 0) s.substring(compressed + 2) else ""
        val head = parseGroups(left)
        val tail = parseGroups(right)
        if (head == null || tail == null) return null
        val total = head.size + tail.size
        return if (compressed >= 0) {
            if (total > 7) return null
            val out = IntArray(8)
            head.copyInto(out, 0)
            tail.copyInto(out, 8 - tail.size)
            out
        } else {
            if (total != 8) return null
            head + tail
        }
    }

    /** Parses colon-separated IPv6 groups; an embedded IPv4 tail counts as two groups. */
    private fun parseGroups(part: String): IntArray? {
        if (part.isEmpty()) return IntArray(0)
        val tokens = part.split(':')
        val groups = ArrayList<Int>(tokens.size)
        for ((index, token) in tokens.withIndex()) {
            if (token.isEmpty()) return null
            if (token.contains('.')) {
                if (index != tokens.size - 1) return null
                val v4 = parseIpv4(token) ?: return null
                groups.add((v4[0] shl 8) or v4[1])
                groups.add((v4[2] shl 8) or v4[3])
                continue
            }
            if (token.length > 4 || !token.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return null
            groups.add(token.toInt(16))
        }
        return groups.toIntArray()
    }
}
