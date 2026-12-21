package dev.hopline.client.ui

import dev.hopline.client.InviteFields
import dev.hopline.client.status.HostStatusSources
import dev.hopline.client.status.StatusColumn
import dev.hopline.client.status.StatusPlayer
import dev.hopline.client.status.StatusSectionProvider
import dev.hopline.client.status.StatusSections
import dev.hopline.host.HoplineHost
import dev.hopline.invite.HopInviteCodec
import dev.hopline.api.transport.HoplineTransports
import dev.hopline.api.transport.TransportStatus
import dev.hopline.client.RouteHints
import dev.hopline.p2p.P2pDiagnostics
import dev.hopline.p2p.relay.RelayMap
import net.minecraft.locale.Language
import net.minecraft.network.chat.Component
import java.net.URI

/**
 * Hopline's built-in status screen sections: the host's invite ([InviteSection]), the direct
 * connection diagnostics ([ConnectionSection]) and the players in the shared world
 * ([PlayersSection]). Registered once from HoplineClient.init().
 */
internal object BuiltinStatusSections {
    /** The invite code last copied by the status screen, shown as copied while it is still current. */
    @Volatile
    var copiedCode: String? = null

    private var registered = false

    fun register() {
        if (registered) return
        registered = true
        StatusSections.register(InviteSection)
        StatusSections.register(ConnectionSection)
        StatusSections.register(PlayersSection)
    }

    /** The invite code to show and copy: the active host source's own, or Hopline's running session code. */
    fun activeInviteCode(): String? =
        HostStatusSources.active()?.inviteCode() ?: HoplineHost.current()?.inviteCode()

    /** Tells whoever produced the active invite code that it is leaving Hopline's hands (copied or shown unmasked). */
    fun markInviteShared() {
        val source = HostStatusSources.active()
        if (source?.inviteCode() != null) {
            source.onInviteShared()
        } else {
            HoplineHost.current()?.markInviteShared()
        }
    }

    private val InviteSection = object : StatusSectionProvider {
        override val id: String = "hopline:invite"
        override val order: Int = 0
        override val column: StatusColumn = StatusColumn.LEFT

        override fun visible(): Boolean =
            HostStatusSources.active()?.inviteCode() != null || HoplineHost.current() != null

        override fun title(): Component = Component.translatable("hopline.invite.title")

        override fun draw(cols: InfoColumns) {
            val code = BuiltinStatusSections.activeInviteCode()
            val session = HoplineHost.current()
            val worldName = session?.worldName
                ?: code?.let { HopInviteCodec.decode(it)?.name }.orEmpty()
            cols.plainLine(worldName, HoplineScreen.MUTED)
            val shown = when {
                code == null -> Component.translatable("hopline.invite.preparing").string
                else -> InviteFields.alwaysMasked(code.take(MAX_SHOWN), 0, code) + if (code.length > MAX_SHOWN) "…" else ""
            }
            if (code == null) {
                cols.wrappedLine(shown, HoplineScreen.TEXT)
            } else {
                cols.plainLine(shown, HoplineScreen.TEXT)
            }
            val copied = BuiltinStatusSections.copiedCode
            if (code != null && code == copied) {
                cols.wrappedLine(Component.translatable("hopline.invite.copied").string, HoplineScreen.GOOD)
            } else if (code != null && copied != null) {
                cols.wrappedLine(Component.translatable("hopline.invite.changed").string, HoplineScreen.AMBER)
            }
            val transports = session?.transports().orEmpty()
            val routes = if (session == null) HostStatusSources.active()?.routes().orEmpty() else emptyList()
            val lan = transports.any { it.type == "lan" || it.type == "tailscale" } ||
                routes.any { it.equals("lan", true) || it.equals("tailscale", true) }
            val upnp = transports.any { it.type == "upnp" } || routes.any { it.equals("upnp", true) }
            val p2p = transports.any { it.type == "p2p" } || routes.any { it.equals("p2p", true) }
            stateItem(cols, "hopline.invite.lan", if (lan) READY else NONE)
            val upnpState = when {
                upnp -> READY
                session != null && !session.upnpFinished -> WAIT
                else -> NONE
            }
            val p2pState = when {
                p2p -> READY
                session != null && !session.p2pFinished -> WAIT
                else -> NONE
            }
            stateItem(cols, "hopline.invite.upnp", upnpState)
            stateItem(cols, "hopline.invite.p2p", p2pState)
            for (transport in HoplineTransports.all()) {
                val status = runCatching { transport.status() }.getOrNull()
                val state = when {
                    session != null && session.isHostedBy(transport) -> READY
                    status?.state == TransportStatus.State.UNAVAILABLE -> NONE
                    session != null && (!session.providersFinished || status?.state == TransportStatus.State.STARTING) -> WAIT
                    else -> NONE
                }
                val detail = if (state == NONE) status?.detail?.let { RouteHints.component(it).string } else null
                if (detail != null) {
                    cols.item(Component.literal(transport.displayName), detail, HoplineScreen.MUTED)
                } else {
                    stateItem(cols, Component.literal(transport.displayName), state)
                }
            }
            cols.wrappedLine(Component.translatable("hopline.invite.how").string, HoplineScreen.MUTED)
            cols.wrappedLine(Component.translatable("hopline.invite.online").string, HoplineScreen.MUTED)
        }

        private fun stateItem(cols: InfoColumns, key: String, state: Int) = stateItem(cols, Component.translatable(key), state)

        private fun stateItem(cols: InfoColumns, label: Component, state: Int) {
            val (stateKey, color) = when (state) {
                READY -> "hopline.invite.ready" to HoplineScreen.GOOD
                WAIT -> "hopline.invite.waiting" to HoplineScreen.AMBER
                else -> "hopline.invite.unavailable" to HoplineScreen.MUTED
            }
            cols.item(label, Component.translatable(stateKey).string, color)
        }
    }

    private val ConnectionSection = object : StatusSectionProvider {
        override val id: String = "hopline:connection"
        override val order: Int = 100
        override val column: StatusColumn = StatusColumn.RIGHT

        override fun visible(): Boolean = HostStatusSources.active() != null

        override fun title(): Component = Component.translatable("hopline.status.section.connection")

        override fun draw(cols: InfoColumns) {
            val source = HostStatusSources.active() ?: return
            val routes = source.routes()
            if (routes.isEmpty()) {
                cols.item("hopline.status.label.routes", Component.translatable("hopline.status.none").string, HoplineUi.GRAY)
            } else {
                cols.item("hopline.status.label.routes", routes.joinToString(" · "))
            }

            val relay = P2pDiagnostics.relay
            var relayHover: String? = null
            val (relayText, relayColor) = if (relay == null) {
                Component.translatable("hopline.status.p2p.relay.off").string to HoplineUi.GRAY
            } else {
                val regionName = relayDisplayName(relay.first)
                val (stateKey, color) = when (relay.second) {
                    "connected" -> "hopline.status.p2p.relay.connected" to HoplineScreen.GOOD
                    "rate_limited" -> "hopline.status.p2p.relay.rate_limited" to HoplineScreen.AMBER
                    "connecting" -> "hopline.status.p2p.relay.connecting" to HoplineScreen.AMBER
                    else -> "hopline.status.p2p.relay.retrying" to HoplineScreen.AMBER
                }
                val base = Component.translatable(stateKey, regionName).string
                val pick = RelayMap.lastPick
                val text = if (pick != null && sameRelayHost(relay.first, pick.url)) {
                    val reasonKey = when (pick.reason) {
                        RelayMap.PickReason.PREFERRED -> "hopline.status.p2p.relay.reason.preferred"
                        RelayMap.PickReason.FASTEST -> "hopline.status.p2p.relay.reason.fastest"
                        RelayMap.PickReason.NO_REPLY -> "hopline.status.p2p.relay.reason.no_reply"
                    }
                    val reason = Component.translatable(reasonKey).string
                    val latency = pick.latencyMs?.let { " · $it ms" } ?: ""
                    relayHover = "$base$latency — $reason"
                    // Short on the row (it is narrow): connected shows only region and latency; the reason
                    // is spelled out when it is not the usual one, and always in the hover text.
                    val head = if (relay.second == "connected") regionName else base
                    if (pick.reason == RelayMap.PickReason.PREFERRED) "$head$latency" else "$head$latency — $reason"
                } else {
                    base
                }
                text to color
            }
            cols.item("hopline.status.label.relay", relayText, relayColor, relayHover)

            val (natKey, natColor) = when (P2pDiagnostics.natMapping) {
                "consistent" -> "hopline.status.p2p.nat_consistent" to HoplineScreen.GOOD
                "varies" -> "hopline.status.p2p.nat_varies" to HoplineScreen.ERROR
                else -> "hopline.status.p2p.nat_unknown" to HoplineScreen.AMBER
            }
            cols.item("hopline.status.label.nat", Component.translatable(natKey).string, natColor)

            val (routerText, routerColor) = when (P2pDiagnostics.upnp) {
                "mapped" -> Component.translatable("hopline.status.p2p.upnp_mapped").string to HoplineScreen.GOOD
                "no_router" -> Component.translatable("hopline.status.p2p.upnp_no_router").string to HoplineScreen.AMBER
                "refused" -> Component.translatable("hopline.status.p2p.upnp_refused").string to HoplineScreen.ERROR
                "cgnat" -> Component.translatable("hopline.status.upnp.cgnat_short").string to HoplineScreen.AMBER
                else -> "-" to HoplineUi.GRAY
            }
            cols.item("hopline.status.label.router", routerText, routerColor)

            dev.hopline.p2p.VoiceStatus.line()?.let { t ->
                cols.item("hopline.status.label.voice", Component.translatable(t.key, *t.args.toTypedArray()).string)
            }

            val peer = P2pDiagnostics.lastRequestPeer
            val requestAt = P2pDiagnostics.lastRequestAtMillis
            if (peer != null && requestAt != null) {
                val via = P2pDiagnostics.lastRequestVia
                val suffix = if (via != null) {
                    Component.translatable(
                        "hopline.status.p2p.via",
                        when (via) {
                            "ntfy" -> "ntfy"
                            "relay" -> "relay"
                            else -> "Drive"
                        },
                    ).string
                } else {
                    ""
                }
                cols.item("hopline.status.label.last_request", "$peer, ${formatRelativeShort(requestAt)}$suffix")
            }

            P2pDiagnostics.lastResult?.let { result ->
                val resultKey = when (result) {
                    "connected" -> "hopline.status.p2p.result_connected"
                    "failed" -> "hopline.status.p2p.result_failed"
                    "no_answer" -> "hopline.status.p2p.result_no_answer"
                    else -> null
                }
                if (resultKey != null) {
                    val summary = punchSentReceived(P2pDiagnostics.lastPunch)
                    val value = Component.translatable(resultKey).string + if (summary != null) " ($summary)" else ""
                    val color = when (result) {
                        "connected" -> HoplineScreen.GOOD
                        "failed" -> HoplineScreen.ERROR
                        else -> HoplineScreen.AMBER
                    }
                    cols.item("hopline.status.label.last_punch", value, color)
                }
            }
        }
    }

    private val PlayersSection = object : StatusSectionProvider {
        override val id: String = "hopline:players"
        override val order: Int = 200
        override val column: StatusColumn = StatusColumn.LEFT

        override fun visible(): Boolean = HostStatusSources.active() != null

        override fun title(): Component {
            val count = HostStatusSources.active()?.players()?.size ?: 0
            return Component.translatable("hopline.status.section.players", count)
        }

        override fun draw(cols: InfoColumns) {
            val players = HostStatusSources.active()?.players().orEmpty()
            if (players.isEmpty()) {
                cols.plainLine(Component.translatable("hopline.status.no_players").string, COLOR_DIM)
                return
            }
            for (player in players) {
                cols.plainLine(playerLine(player), HoplineScreen.TEXT)
            }
        }
    }

    // The invite section states: check in progress, ready, or unavailable.
    private const val READY = 0
    private const val WAIT = 1
    private const val NONE = 2
    private const val MAX_SHOWN = 40
    private const val COLOR_DIM = 0xFFCCCCCC.toInt()
}

private fun relayDisplayName(url: String): String {
    val lang = Language.getInstance()
    val region = RelayMap.regionOf(url)
    val regionKey = "hopline.status.relay.region.$region"
    if (lang.has(regionKey)) {
        return Component.translatable(regionKey).string
    }
    val builtin = RelayMap.BUILTIN_RELAYS.firstOrNull { entry ->
        val entryRegion = entry.region
        entryRegion != null && RelayMap.isOwnRelay(entry.url) && sameRelayHost(url, entry.url)
    }
    val builtinRegion = builtin?.region
    if (builtinRegion != null) {
        val builtinKey = "hopline.status.relay.region.builtin.$builtinRegion"
        if (lang.has(builtinKey)) {
            return Component.translatable(builtinKey).string
        }
    }
    val host = runCatching { URI(url).host }.getOrNull() ?: url
    val label = host.substringBefore('.')
    return if (label.length > 18) label.take(18) + "…" else label
}

private fun sameRelayHost(a: String, b: String): Boolean {
    val hostA = runCatching { URI(a).host }.getOrNull() ?: return false
    val hostB = runCatching { URI(b).host }.getOrNull() ?: return false
    return hostA == hostB
}

private fun formatRelativeShort(atMillis: Long): String {
    val elapsedSec = ((System.currentTimeMillis() - atMillis) / 1000L).coerceAtLeast(0L)
    return when {
        elapsedSec < 60L -> "$elapsedSec s"
        elapsedSec < 3600L -> "${elapsedSec / 60L} min"
        else -> "${elapsedSec / 3600L} h"
    }
}

private fun punchSentReceived(describe: String?): String? {
    if (describe == null) return null
    return describe.substringBefore(", pairs tried=")
}

private fun playerLine(player: StatusPlayer): String {
    val base = "${player.name} — ${player.route}"
    val rtt = player.rttMs
    return if (rtt != null) "$base · $rtt ms" else base
}
