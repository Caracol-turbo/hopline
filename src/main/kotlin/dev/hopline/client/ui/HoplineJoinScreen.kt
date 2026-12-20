package dev.hopline.client.ui

import dev.hopline.Hopline
import dev.hopline.client.HoplineClient
import dev.hopline.compat.connectToServer
import dev.hopline.compat.otherServerData
import dev.hopline.compat.serverAddress
import dev.hopline.compat.show
import dev.hopline.invite.HopInvite
import dev.hopline.join.ActiveTunnel
import dev.hopline.join.TransportConnector
import dev.hopline.p2p.P2pClient
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.gui.screens.TitleScreen
import net.minecraft.network.chat.Component

/** Connecting to a `hop1:` invite: tries the host's transports, then hands the address to vanilla. */
internal class HoplineJoinScreen(
    private val parent: Screen?,
    private val invite: HopInvite,
) : HoplineScreen(Component.translatable("hopline.join.title")) {
    @Volatile
    private var cancelled = false

    @Volatile
    private var status: Component = Component.translatable("hopline.join.direct")

    @Volatile
    private var failed = false

    @Volatile
    private var pending: P2pClient? = null

    private var started = false
    private var button: Button? = null

    private val worldName: String get() = invite.name.ifBlank { "Hopline" }

    override fun init() {
        button = addRenderableWidget(Button.builder(Component.translatable("gui.cancel")) { onClose() }
            .bounds(width / 2 - 100, height / 2 + 40, 200, 20).build())
        if (failed) button?.message = Component.translatable("gui.back")
        if (started) return
        started = true
        val mc = Minecraft.getInstance()
        val peerName = mc.user.name
        Thread({
            val route = try {
                TransportConnector.connect(
                    transports = invite.transports,
                    store = null,
                    roomId = invite.room,
                    peerName = peerName,
                    isCancelled = { cancelled },
                    onPhase = { phase ->
                        status = Component.translatable(
                            when (phase) {
                                TransportConnector.Phase.DIRECT -> "hopline.join.direct"
                                TransportConnector.Phase.P2P -> "hopline.join.p2p"
                                TransportConnector.Phase.OTHER -> "hopline.join.other"
                            },
                        )
                    },
                    onP2pClient = { pending = it },
                    onProvider = { name -> status = Component.translatable("hopline.join.via", name) },
                )
            } catch (e: Exception) {
                Hopline.LOG.warn("Hopline join failed: {}", e.message)
                null
            }
            mc.execute {
                if (cancelled) {
                    route?.close()
                    return@execute
                }
                if (route == null) {
                    failed = true
                    status = Component.translatable("hopline.join.failed", worldName)
                    button?.message = Component.translatable("gui.back")
                    return@execute
                }
                route.closeable?.let { ActiveTunnel.set(it) }
                HoplineClient.lastJoinWasInvite = true
                connectToServer(
                    parent ?: TitleScreen(),
                    mc,
                    serverAddress(route.host, route.port),
                    otherServerData(worldName, "${route.host}:${route.port}"),
                )
            }
        }, "Hopline-Join").apply { isDaemon = true }.start()
    }

    override fun render(guiGraphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.render(guiGraphics, mouseX, mouseY, partialTick)
        val cx = width / 2
        guiGraphics.drawCenteredString(font, Component.translatable("hopline.join.to", worldName), cx, height / 2 - 30, TEXT)
        guiGraphics.drawCenteredString(font, status, cx, height / 2 - 10, if (failed) ERROR else MUTED)
        if (failed) {
            guiGraphics.drawCenteredString(font, Component.translatable("hopline.join.failed_hint"), cx, height / 2 + 6, MUTED)
        }
    }

    override fun onClose() {
        cancelled = true
        pending?.close()
        Minecraft.getInstance().show(parent)
    }
}
