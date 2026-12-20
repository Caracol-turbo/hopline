package dev.hopline.invite

import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import dev.hopline.p2p.P2pSignal
import dev.hopline.transport.Transport
import dev.hopline.util.Json
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.UUID
import java.util.zip.DataFormatException
import java.util.zip.Deflater
import java.util.zip.Inflater

/**
 * A `hop1:` invite: everything a friend needs to reach a host with no account and no cloud. The room
 * id names the world's signaling channel (ntfy topic, relay request key); the transports are the
 * host's addresses (`lan`, `upnp`, `tailscale`) and its P2P offer (`p2p`), as in PermaLAN's lease.
 */
internal data class HopInvite(
    val name: String,
    val room: String,
    val transports: List<Transport>,
) {
    /** Never prints addresses: an invite lets its holder try to join the world. */
    override fun toString(): String = "HopInvite(name=$name, transports=${transports.map { it.type }})"
}

/**
 * Encodes and decodes `hop1:` invites. The prefix has never changed; the payload has two formats:
 * format 1 (legacy) is the raw UTF-8 JSON of the invite, which starts with `{`; format 2 starts
 * with the byte `0x02` followed by raw DEFLATE of the same JSON, with a `p2p` offer embedded as a
 * JSON object field `o` instead of an escaped string `addr`. [encode] writes format 2; [decode]
 * reads both.
 */
internal object HopInviteCodec {
    const val PREFIX = "hop1:"
    private const val FORMAT_JSON = '{'.code.toByte()
    private const val FORMAT_DEFLATE: Byte = 0x02
    private const val MAX_INFLATED_BYTES = 64 * 1024
    private const val MAX_NAME_LENGTH = 64
    private const val MAX_TRANSPORTS = 16
    private val gson: Gson = Json.compact

    private data class RawTransport(val type: String? = null, val addr: String? = null, val o: JsonObject? = null)
    private data class RawInvite(
        val v: Int? = null,
        val name: String? = null,
        val room: String? = null,
        val t: List<RawTransport>? = null,
    )

    fun encode(invite: HopInvite): String {
        val raw = RawInvite(
            v = 2,
            name = invite.name.take(MAX_NAME_LENGTH),
            room = invite.room,
            t = invite.transports.map { t ->
                val offer = if (t.type == P2pSignal.TRANSPORT_TYPE) parseJsonObject(t.addr) else null
                if (offer != null) RawTransport(t.type, o = offer) else RawTransport(t.type, t.addr)
            },
        )
        val json = gson.toJson(raw).toByteArray(Charsets.UTF_8)
        val deflated = deflate(json)
        val payload = ByteArray(deflated.size + 1)
        payload[0] = FORMAT_DEFLATE
        System.arraycopy(deflated, 0, payload, 1, deflated.size)
        return PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(payload)
    }

    fun decode(text: String?): HopInvite? {
        val trimmed = text?.trim() ?: return null
        if (!trimmed.startsWith(PREFIX)) return null
        val payload = trimmed.removePrefix(PREFIX)
        if (payload.isEmpty()) return null
        val bytes = try {
            Base64.getUrlDecoder().decode(payload)
        } catch (_: IllegalArgumentException) {
            return null
        }
        if (bytes.isEmpty()) return null
        return when (bytes[0]) {
            FORMAT_JSON -> decodeJson(bytes, 0, bytes.size, expectedVersion = 1)
            FORMAT_DEFLATE -> {
                val json = inflate(bytes, 1) ?: return null
                decodeJson(json, 0, json.size, expectedVersion = 2)
            }
            else -> null
        }
    }

    private fun decodeJson(bytes: ByteArray, offset: Int, length: Int, expectedVersion: Int): HopInvite? {
        val raw = try {
            gson.fromJson(String(bytes, offset, length, Charsets.UTF_8), RawInvite::class.java)
        } catch (_: Exception) {
            return null
        } ?: return null
        if (raw.v != expectedVersion) return null
        val room = raw.room?.takeIf { isUuid(it) } ?: return null
        val transports = raw.t.orEmpty()
            .mapNotNull { t ->
                val type = t.type?.takeIf { it.isNotBlank() && it.length <= 32 } ?: return@mapNotNull null
                val addr = (t.o?.let { gson.toJson(it) } ?: t.addr)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                Transport(type, addr)
            }
            .take(MAX_TRANSPORTS)
        if (transports.isEmpty()) return null
        return HopInvite(name = raw.name.orEmpty().take(MAX_NAME_LENGTH), room = room, transports = transports)
    }

    /** Returns [text] as a JSON object when it is one, so a `p2p` offer can be embedded without escaping. */
    private fun parseJsonObject(text: String): JsonObject? = try {
        JsonParser.parseString(text).let { if (it.isJsonObject) it.asJsonObject else null }
    } catch (_: Exception) {
        null
    }

    private fun deflate(data: ByteArray): ByteArray {
        val deflater = Deflater(Deflater.BEST_COMPRESSION, true)
        try {
            deflater.setInput(data)
            deflater.finish()
            val out = ByteArrayOutputStream(data.size)
            val buf = ByteArray(1024)
            while (!deflater.finished()) {
                val n = deflater.deflate(buf)
                if (n > 0) out.write(buf, 0, n)
            }
            return out.toByteArray()
        } finally {
            deflater.end()
        }
    }

    /** Raw-inflates the bytes after the format byte; null on malformed input, trailing bytes or output over [MAX_INFLATED_BYTES]. */
    private fun inflate(data: ByteArray, offset: Int): ByteArray? {
        if (offset >= data.size) return null
        val inflater = Inflater(true)
        try {
            inflater.setInput(data, offset, data.size - offset)
            val out = ByteArrayOutputStream()
            val buf = ByteArray(4096)
            while (!inflater.finished()) {
                val n = try {
                    inflater.inflate(buf)
                } catch (_: DataFormatException) {
                    return null
                }
                if (n > 0) {
                    if (out.size() + n > MAX_INFLATED_BYTES) return null
                    out.write(buf, 0, n)
                } else {
                    // No output and no progress possible: truncated input, needs a dictionary, or stuck.
                    return null
                }
            }
            if (inflater.remaining != 0) return null
            return out.toByteArray()
        } finally {
            inflater.end()
        }
    }

    private fun isUuid(value: String): Boolean = try {
        UUID.fromString(value).toString().equals(value, ignoreCase = true)
    } catch (_: IllegalArgumentException) {
        false
    }
}
