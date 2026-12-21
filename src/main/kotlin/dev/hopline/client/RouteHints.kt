package dev.hopline.client

import dev.hopline.Hopline
import dev.hopline.api.transport.HoplineTransport
import dev.hopline.api.transport.HoplineTransports
import dev.hopline.api.transport.RouteAdvice
import dev.hopline.api.transport.SlowRelayContext
import dev.hopline.api.transport.Text
import dev.hopline.client.status.StatusButton
import dev.hopline.client.status.StatusColumn
import dev.hopline.client.status.StatusSectionProvider
import dev.hopline.client.status.StatusSections
import dev.hopline.client.ui.HoplineScreen
import dev.hopline.client.ui.InfoColumns
import dev.hopline.compat.TOAST_PERIODIC
import dev.hopline.compat.chatMessage
import dev.hopline.compat.longToast
import dev.hopline.compat.runCommandClick
import dev.hopline.host.HoplineHost
import dev.hopline.join.ActiveTunnel
import dev.hopline.join.SlowRelay
import dev.hopline.p2p.P2pClient
import dev.hopline.p2p.RelayHealth
import net.minecraft.ChatFormatting
import net.minecraft.client.Minecraft
import net.minecraft.network.chat.Component

/**
 * Asks the add-on routes ([HoplineTransport.slowRelayAdvice]) what to tell the player when a
 * session runs over a slow relay ([SlowRelay]), and shows it once per session: a toast and a chat
 * line for a guest, a status-screen section and a chat line for a host. "Don't show again"
 * (`/hopline hint off <type>`) is stored per route type in [ClientPrefs].
 */
internal object RouteHints {
    private const val RELAY_PATH_KIND = "relay"
    private const val FIRST_CHECK_MS = 15_000L
    private const val CHECK_EVERY_MS = 5_000L

    // Host side: per hosting session. Client thread, except the fields marked volatile.
    private var hostSession: HoplineHost.Session? = null
    private var hostAsked = false
    private var hostCheckedAt = 0L
    private var hostLastRtt: Int? = null

    private data class Shown(val type: String, val advice: RouteAdvice)

    @Volatile
    private var hostAdvice: Shown? = null

    @Volatile
    private var hostSlowPlayers: List<String> = emptyList()

    fun component(text: Text): Component = Component.translatable(text.key, *text.args.toTypedArray())

    fun offCommand(type: String): String = "/hopline hint off $type"

    /** Registers the host's advice section of the status screen. */
    fun register() {
        StatusSections.register(HostAdviceSection)
    }

    private fun routeOf(onRelay: Boolean, health: RelayHealth?): SlowRelay.Route = when {
        !onRelay -> SlowRelay.Route.DIRECT
        health?.ownRelay == true -> SlowRelay.Route.OWN_RELAY
        else -> SlowRelay.Route.PUBLIC_RELAY
    }

    /** First advice to show, logging the log-only ones. Off the render thread. */
    private fun ask(ctxFor: (HoplineTransport) -> SlowRelayContext, where: String, why: String): Shown? {
        var shown: Shown? = null
        for (t in HoplineTransports.all()) {
            val advice = try {
                t.slowRelayAdvice(ctxFor(t))
            } catch (e: Throwable) {
                Hopline.LOG.warn("{}: {} advice failed: {}", where, t.displayName, e.toString())
                null
            } ?: continue
            if (advice.logOnly) {
                Hopline.LOG.info("{}: slow relay; {}: {} ({})", where, t.displayName, advice.body.key, why)
                continue
            }
            Hopline.LOG.info("{}: slow relay; {} suggests {} ({})", where, t.displayName, advice.body.key, why)
            if (shown == null && ClientPrefs.hintEnabled(t.type)) shown = Shown(t.type, advice)
        }
        return shown
    }

    /** A guest's P2P session just reached the world: watch it and speak up once if it stays slow. */
    fun watchGuest(mc: Minecraft, client: P2pClient, offeredTypes: Set<String>) {
        if (HoplineTransports.all().isEmpty()) return
        Thread({
            try {
                Thread.sleep(FIRST_CHECK_MS)
                var lastRtt: Int? = null
                while (ActiveTunnel.current() === client) {
                    val stats = client.stats()
                    val health = client.relayHealth()
                    val rtt = stats?.rttMs
                    // "Stays above": the lower of the last two samples.
                    val sustained = if (rtt != null && lastRtt != null) minOf(rtt, lastRtt) else null
                    lastRtt = rtt
                    val input = SlowRelay.Input(
                        route = routeOf(stats?.pathKind == RELAY_PATH_KIND, health),
                        rateLimited = health?.rateLimited ?: false,
                        throttledForMs = health?.throttledForMs ?: 0L,
                        rttMs = sustained,
                    )
                    if (SlowRelay.isSlow(input)) {
                        val shown = ask(
                            { t -> SlowRelayContext(SlowRelayContext.Side.GUEST, t.type in offeredTypes, emptyList()) },
                            "Join", SlowRelay.describe(input),
                        )
                        if (shown != null) mc.execute { if (mc.level != null) show(mc, shown, toast = true) }
                        return@Thread
                    }
                    Thread.sleep(CHECK_EVERY_MS)
                }
            } catch (_: InterruptedException) {
            }
        }, "Hopline-Route-Hint").apply { isDaemon = true }.start()
    }

    /** Client tick: checks the hosted world's P2P guests every few seconds. */
    fun tickHost(mc: Minecraft) {
        val s = HoplineHost.current()
        if (s !== hostSession) {
            hostSession = s
            hostAsked = false
            hostAdvice = null
            hostSlowPlayers = emptyList()
            hostLastRtt = null
        }
        if (s == null || HoplineTransports.all().isEmpty()) return
        val now = System.currentTimeMillis()
        if (now - hostCheckedAt < CHECK_EVERY_MS) return
        hostCheckedAt = now
        val host = s.p2pHost ?: return
        val relayed = host.stats().filter { it.connected && it.pathKind == RELAY_PATH_KIND }
        if (hostAsked) {
            // Advice already given: keep the list of players on the relay current for the status screen.
            if (hostAdvice != null) hostSlowPlayers = relayed.map { it.peerName }.distinct().sorted()
            return
        }
        if (relayed.isEmpty()) {
            hostLastRtt = null
            return
        }
        val health = host.relayHealth()
        val rtt = relayed.mapNotNull { it.rttMs }.maxOrNull()
        val last = hostLastRtt
        val sustained = if (rtt != null && last != null) minOf(rtt, last) else null
        hostLastRtt = rtt
        val input = SlowRelay.Input(
            route = routeOf(true, health),
            rateLimited = health?.rateLimited ?: false,
            throttledForMs = health?.throttledForMs ?: 0L,
            rttMs = sustained,
        )
        if (!SlowRelay.isSlow(input)) return
        hostAsked = true
        val players = relayed.map { it.peerName }.distinct().sorted()
        Thread({
            val shown = ask(
                { SlowRelayContext(SlowRelayContext.Side.HOST, null, players) },
                "Host", SlowRelay.describe(input),
            ) ?: return@Thread
            mc.execute {
                if (HoplineHost.current() !== s) return@execute
                hostAdvice = shown
                hostSlowPlayers = players
                if (mc.level != null) show(mc, shown, toast = false)
            }
        }, "Hopline-Route-Hint").apply { isDaemon = true }.start()
    }

    /** Toast (guest) and a chat line with "Don't show again". */
    private fun show(mc: Minecraft, shown: Shown, toast: Boolean) {
        val title = component(shown.advice.title)
        val body = component(shown.advice.body)
        if (toast) mc.longToast(TOAST_PERIODIC, title, body)
        val off = Component.translatable("hopline.hint.dont_show")
            .withStyle { it.withColor(ChatFormatting.GRAY).withUnderlined(true).withClickEvent(runCommandClick(offCommand(shown.type))) }
        mc.chatMessage(
            Component.empty()
                .append(title.copy().withStyle(ChatFormatting.GOLD))
                .append(Component.literal(" — "))
                .append(body)
                .append(Component.literal(" "))
                .append(off),
        )
    }

    /** "Don't show again" for route [type]. */
    @JvmStatic
    fun turnOff(mc: Minecraft, type: String) {
        ClientPrefs.setHintEnabled(type, false)
        if (hostAdvice?.type == type) {
            hostAdvice = null
            hostSlowPlayers = emptyList()
        }
        val name = HoplineTransports.forType(type)?.displayName ?: type
        Hopline.LOG.info("Route hint for {} turned off", type)
        mc.chatMessage(Component.translatable("hopline.hint.off", name))
    }

    private val HostAdviceSection = object : StatusSectionProvider {
        override val id: String = "hopline:route-hint"
        override val order: Int = 50
        override val column: StatusColumn = StatusColumn.LEFT

        override fun visible(): Boolean = hostAdvice != null

        override fun title(): Component = hostAdvice?.let { component(it.advice.title) } ?: Component.empty()

        override fun draw(cols: InfoColumns) {
            val shown = hostAdvice ?: return
            cols.wrappedLine(component(shown.advice.body).string, HoplineScreen.AMBER)
            val players = hostSlowPlayers
            if (players.isNotEmpty()) {
                cols.wrappedLine(Component.translatable("hopline.hint.slow_players", players.joinToString(", ")).string, HoplineScreen.MUTED)
            }
        }

        override fun buttons(): List<StatusButton> {
            val type = hostAdvice?.type ?: return emptyList()
            return listOf(StatusButton(Component.translatable("hopline.hint.dont_show_button")) { turnOff(Minecraft.getInstance(), type) })
        }
    }
}
