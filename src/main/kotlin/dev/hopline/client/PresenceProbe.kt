package dev.hopline.client

import dev.hopline.invite.HopInvite
import dev.hopline.p2p.NtfySignal
import dev.hopline.p2p.P2pSignal
import dev.hopline.p2p.Presence
import dev.hopline.p2p.relay.RelayClient
import dev.hopline.p2p.relay.RelayIdentity
import dev.hopline.p2p.relay.RelayMap
import dev.hopline.p2p.relay.RelaySignal
import net.minecraft.ChatFormatting
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

internal sealed interface PresenceResult {
    data class Online(val rttMs: Long) : PresenceResult

    /** Relay reachable or not, no answer within the timeout. */
    data object Offline : PresenceResult

    /** The invite has no p2p transport, or its offer has no relay/rid. */
    data object Unknown : PresenceResult
}

internal data class PresenceView(
    val motdKey: String,
    val motdColor: ChatFormatting,
    val ping: Long,
    val reachable: Boolean,
)

internal fun presenceView(r: PresenceResult): PresenceView = when (r) {
    is PresenceResult.Online ->
        PresenceView("hopline.serverlist.motd.online", ChatFormatting.GRAY, r.rttMs.coerceAtLeast(1), true)
    PresenceResult.Offline ->
        PresenceView("hopline.serverlist.motd.offline", ChatFormatting.DARK_GRAY, -1, false)
    PresenceResult.Unknown ->
        PresenceView("hopline.serverlist.motd", ChatFormatting.GRAY, 0, true)
}

/** Asks a host, through its relay, whether it is online. Never logs invites, addresses or tokens. */
internal object PresenceProbe {
    private val random = SecureRandom()

    /** BLOCKING (up to [timeoutMs] plus connect setup): call off the render thread. */
    fun probe(invite: HopInvite, timeoutMs: Long = 4_000): PresenceResult {
        val transport = invite.transports.firstOrNull { it.type == P2pSignal.TRANSPORT_TYPE }
            ?: return PresenceResult.Unknown
        val offer = try {
            P2pSignal.decodeOffer(transport)
        } catch (_: Exception) {
            null
        } ?: return PresenceResult.Unknown
        val relayUrl = offer.relay ?: return PresenceResult.Unknown
        val rid = offer.rid?.let { P2pSignal.decodeBase64(it) }?.takeIf { it.size == 32 }
            ?: return PresenceResult.Unknown

        val startedAt = System.nanoTime()
        var client: RelayClient? = null
        return try {
            val key = NtfySignal.key(invite.room, offer.pub)
            val nonce = ByteArray(16).also { random.nextBytes(it) }
            val sentAt = AtomicLong(0L)
            val rttMs = AtomicLong(-1L)
            val done = CountDownLatch(1)
            val pingSent = AtomicBoolean(false)
            val denied = AtomicBoolean(false)

            val relay = RelayClient(
                relayUrl = relayUrl,
                identity = RelayIdentity.generate(),
                authToken = RelayMap.tokenFor(relayUrl),
                onDatagram = { source, data ->
                    try {
                        val sealed = RelaySignal.decode(data, RelaySignal.KIND_PRESENCE_ACK)
                        val plain = sealed?.let { NtfySignal.open(key, it) }
                        val got = plain?.let { Presence.decodeAck(it) }
                        if (source.contentEquals(rid) && got != null && MessageDigest.isEqual(got, nonce) &&
                            pingSent.get()
                        ) {
                            rttMs.set((System.nanoTime() - sentAt.get()) / 1_000_000L)
                            done.countDown()
                        }
                    } catch (_: Exception) {
                        // Not a valid answer: keep waiting.
                    }
                },
                onStateChange = { state ->
                    when (state) {
                        RelayClient.State.CONNECTED -> {
                            if (pingSent.compareAndSet(false, true)) {
                                sentAt.set(System.nanoTime())
                                val ping = NtfySignal.seal(key, Presence.encodePing(nonce))
                                val sent = client?.send(rid, RelaySignal.encode(RelaySignal.KIND_PRESENCE, ping)) ?: false
                                if (!sent) pingSent.set(false)
                            }
                        }
                        RelayClient.State.DENIED -> {
                            denied.set(true)
                            done.countDown()
                        }
                        else -> {}
                    }
                },
            )
            client = relay
            relay.start()
            val remainingMs = timeoutMs - (System.nanoTime() - startedAt) / 1_000_000L
            if (remainingMs > 0) done.await(remainingMs, TimeUnit.MILLISECONDS)
            val rtt = rttMs.get()
            if (rtt >= 0 && !denied.get()) PresenceResult.Online(rtt) else PresenceResult.Offline
        } catch (_: Exception) {
            PresenceResult.Offline
        } finally {
            try {
                client?.close()
            } catch (_: Exception) {
            }
        }
    }
}
