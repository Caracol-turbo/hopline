package dev.hopline.update

/** Version comparison for update checks: dotted numbers with an optional leading `v` and suffix. */
internal object Versions {
    /**
     * Parses [text] like "1.3.1", "v1.3", "1.3.0-beta" or "1.3.0+build" into three numbers
     * (missing parts are 0), or null when it is not 1..3 dot-separated non-negative integers.
     */
    fun parse(text: String?): IntArray? {
        if (text == null) return null
        var s = text
        if (s.startsWith("v") || s.startsWith("V")) s = s.substring(1)
        val cut = s.indexOfFirst { it == '-' || it == '+' }
        if (cut >= 0) s = s.substring(0, cut)
        val parts = s.split('.')
        if (parts.isEmpty() || parts.size > 3) return null
        val out = IntArray(3)
        for (i in parts.indices) {
            val part = parts[i]
            if (part.isEmpty() || part.any { it !in '0'..'9' }) return null
            out[i] = part.toIntOrNull() ?: return null
        }
        return out
    }

    /** Compares two parsed versions numeric per part: negative when [a] < [b], 0 when equal, positive when [a] > [b]. */
    fun compare(a: IntArray, b: IntArray): Int {
        val n = maxOf(a.size, b.size)
        for (i in 0 until n) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x.compareTo(y)
        }
        return 0
    }

    /** True when [latest] is a newer version than [installed]; false when either does not parse. */
    fun isNewer(latest: String?, installed: String?): Boolean {
        val l = parse(latest) ?: return false
        val i = parse(installed) ?: return false
        return compare(l, i) > 0
    }
}
