package dev.hopline.p2p

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.util.Base64

/**
 * The tiny "are you online?" exchange behind a server-list entry. Both messages are sealed with
 * the world's signaling key ([NtfySignal.seal]) and carried through the host's relay, so the relay
 * only sees opaque bytes. The nonce ties an answer to the ping that asked for it.
 */
internal object Presence {
    private const val VERSION = 1
    private const val MAX_NONCE_BYTES = 64

    fun encodePing(nonce: ByteArray): ByteArray = JsonObject().apply {
        addProperty("v", VERSION)
        addProperty("n", Base64.getEncoder().encodeToString(nonce))
    }.toString().toByteArray(Charsets.UTF_8)

    fun decodePing(bytes: ByteArray): ByteArray? = nonceOf(bytes, requireOk = false)

    fun encodeAck(nonce: ByteArray): ByteArray = JsonObject().apply {
        addProperty("v", VERSION)
        addProperty("n", Base64.getEncoder().encodeToString(nonce))
        addProperty("ok", true)
    }.toString().toByteArray(Charsets.UTF_8)

    fun decodeAck(bytes: ByteArray): ByteArray? = nonceOf(bytes, requireOk = true)

    private fun nonceOf(bytes: ByteArray, requireOk: Boolean): ByteArray? = try {
        val root = JsonParser.parseString(String(bytes, Charsets.UTF_8))
        if (!root.isJsonObject) {
            null
        } else {
            val obj = root.asJsonObject
            val v = obj.get("v")
            val n = obj.get("n")
            val ok = obj.get("ok")
            val versionOk = v != null && v.isJsonPrimitive && v.asJsonPrimitive.isNumber && v.asInt == VERSION
            val nonceOk = n != null && n.isJsonPrimitive && n.asJsonPrimitive.isString
            val okOk = !requireOk || (ok != null && ok.isJsonPrimitive && ok.asJsonPrimitive.isBoolean && ok.asBoolean)
            if (!versionOk || !nonceOk || !okOk) {
                null
            } else {
                Base64.getDecoder().decode(n.asString).takeIf { it.isNotEmpty() && it.size <= MAX_NONCE_BYTES }
            }
        }
    } catch (_: Exception) {
        null
    }
}

/** Host side: answers presence pings, rate-limited. Pure except for the injected clock. */
internal class PresenceResponder(private val now: () -> Long = System::currentTimeMillis) {
    private val lock = Any()
    private val globalTimes = ArrayDeque<Long>()
    private val perSource = LinkedHashMap<String, ArrayDeque<Long>>()

    /** True when a reply to [source] (a 32-byte relay endpoint id) is within both limits; counts it. */
    fun allow(source: ByteArray): Boolean = synchronized(lock) {
        val t = now()
        prune(globalTimes, t, GLOBAL_WINDOW_MS)
        if (globalTimes.size >= GLOBAL_LIMIT) return false
        val key = source.joinToString("") { "%02x".format(it) }
        val times = perSource.remove(key) ?: ArrayDeque()
        prune(times, t, SOURCE_WINDOW_MS)
        if (times.size >= SOURCE_LIMIT) {
            perSource[key] = times
            return false
        }
        times.addLast(t)
        perSource[key] = times
        while (perSource.size > MAX_SOURCES) perSource.remove(perSource.keys.first())
        globalTimes.addLast(t)
        true
    }

    private fun prune(times: ArrayDeque<Long>, t: Long, window: Long) {
        while (times.isNotEmpty() && t - times.first() >= window) times.removeFirst()
    }

    private companion object {
        const val GLOBAL_LIMIT = 30
        const val GLOBAL_WINDOW_MS = 60_000L
        const val SOURCE_LIMIT = 3
        const val SOURCE_WINDOW_MS = 10_000L
        const val MAX_SOURCES = 256
    }
}
