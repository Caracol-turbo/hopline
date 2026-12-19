package dev.hopline.invite

import com.google.gson.Gson
import dev.hopline.transport.Transport
import dev.hopline.util.Json
import java.util.Base64
import java.util.UUID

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

internal object HopInviteCodec {
    const val PREFIX = "hop1:"
    private const val MAX_NAME_LENGTH = 64
    private const val MAX_TRANSPORTS = 16
    private val gson: Gson = Json.compact

    private data class RawTransport(val type: String? = null, val addr: String? = null)
    private data class RawInvite(
        val v: Int? = null,
        val name: String? = null,
        val room: String? = null,
        val t: List<RawTransport>? = null,
    )

    fun encode(invite: HopInvite): String {
        val raw = RawInvite(
            v = 1,
            name = invite.name.take(MAX_NAME_LENGTH),
            room = invite.room,
            t = invite.transports.map { RawTransport(it.type, it.addr) },
        )
        val json = gson.toJson(raw).toByteArray(Charsets.UTF_8)
        return PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(json)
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
        val raw = try {
            gson.fromJson(String(bytes, Charsets.UTF_8), RawInvite::class.java)
        } catch (_: Exception) {
            return null
        } ?: return null
        if (raw.v != 1) return null
        val room = raw.room?.takeIf { isUuid(it) } ?: return null
        val transports = raw.t.orEmpty()
            .mapNotNull { t ->
                val type = t.type?.takeIf { it.isNotBlank() && it.length <= 32 } ?: return@mapNotNull null
                val addr = t.addr?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                Transport(type, addr)
            }
            .take(MAX_TRANSPORTS)
        if (transports.isEmpty()) return null
        return HopInvite(name = raw.name.orEmpty().take(MAX_NAME_LENGTH), room = room, transports = transports)
    }

    private fun isUuid(value: String): Boolean = try {
        UUID.fromString(value).toString().equals(value, ignoreCase = true)
    } catch (_: IllegalArgumentException) {
        false
    }
}
