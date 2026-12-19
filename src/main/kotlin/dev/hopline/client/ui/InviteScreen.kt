package dev.hopline.client.ui

import dev.hopline.client.HoplineClient
import dev.hopline.client.InviteFields
import dev.hopline.compat.show
import dev.hopline.host.HoplineHost
import dev.hopline.players.HoplinePlayers
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.Tooltip
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component

/**
 * "Invite friends": the world's `hop1:` code (masked unless revealed), a Copy button, and whether each
 * way in is ready. The code is copied automatically once the internet path (P2P) is ready.
 */
internal class InviteScreen(private val parent: Screen?) : HoplineScreen(Component.translatable("hopline.invite.title")) {
    private var copiedCode: String? = null
    private var autoCopied = false

    override fun init() {
        val cx = width / 2
        addRenderableWidget(Button.builder(Component.translatable("hopline.invite.copy")) { copy() }
            .bounds(cx - 154, height - 52, 100, 20).build())
        addRenderableWidget(Button.builder(revealLabel()) { btn ->
            InviteFields.revealInvites = !InviteFields.revealInvites
            btn.message = revealLabel()
        }.bounds(cx - 50, height - 52, 100, 20).build())
        addRenderableWidget(Button.builder(Component.translatable("gui.done")) { onClose() }
            .bounds(cx + 54, height - 52, 100, 20).build())
        val world = HoplinePlayers.current()
        if (world != null && HoplineClient.ownsPlayers()) {
            addRenderableWidget(
                Button.builder(offlineLabel(!world.policy.onlineMode)) { btn ->
                    val w = HoplinePlayers.current()
                    val server = Minecraft.getInstance().singleplayerServer
                    if (w != null && server != null) {
                        val next = w.policy.copy(onlineMode = !w.policy.onlineMode)
                        server.execute {
                            HoplinePlayers.updatePolicy(server, next)
                            Minecraft.getInstance().execute { btn.message = offlineLabel(!next.onlineMode) }
                        }
                    }
                }.bounds(cx - 154, height - 76, 308, 20)
                    .tooltip(Tooltip.create(Component.translatable("hopline.invite.offline.tooltip")))
                    .build()
            )
        }
    }

    /** Label saying whether non-premium (offline) friends may join ([allowed]). */
    private fun offlineLabel(allowed: Boolean): Component =
        Component.translatable(if (allowed) "hopline.invite.offline.on" else "hopline.invite.offline.off")

    private fun revealLabel(): Component =
        Component.translatable(if (InviteFields.revealInvites) "hopline.serverlist.hide" else "hopline.serverlist.show")

    private fun copy() {
        val code = HoplineHost.current()?.inviteCode() ?: return
        Minecraft.getInstance().keyboardHandler.clipboard = code
        copiedCode = code
    }

    override fun tick() {
        super.tick()
        val s = HoplineHost.current() ?: return
        // Copy once the internet path is settled, so the copied code has every way in.
        if (!autoCopied && s.p2pFinished && s.upnpFinished) {
            autoCopied = true
            copy()
        }
    }

    override fun render(guiGraphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.render(guiGraphics, mouseX, mouseY, partialTick)
        val cx = width / 2
        var y = 30
        guiGraphics.drawCenteredString(font, title, cx, y, TEXT)
        y += 16
        val s = HoplineHost.current()
        if (s == null) {
            guiGraphics.drawCenteredString(font, Component.translatable("hopline.invite.not_sharing"), cx, y, ERROR)
            return
        }
        guiGraphics.drawCenteredString(font, Component.literal(s.worldName), cx, y, MUTED)
        y += 20
        val code = s.inviteCode()
        val shown = when {
            code == null -> Component.translatable("hopline.invite.preparing")
            else -> Component.literal(InviteFields.maskedInvite(code.take(MAX_SHOWN), 0, code) + if (code.length > MAX_SHOWN) "…" else "")
        }
        guiGraphics.drawCenteredString(font, shown, cx, y, TEXT)
        y += 14
        if (code != null && code == copiedCode) {
            guiGraphics.drawCenteredString(font, Component.translatable("hopline.invite.copied"), cx, y, GOOD)
        } else if (code != null && copiedCode != null) {
            guiGraphics.drawCenteredString(font, Component.translatable("hopline.invite.changed"), cx, y, AMBER)
        }
        y += 22
        val t = s.transports()
        val lan = t.any { it.type == "lan" || it.type == "tailscale" }
        val upnp = t.any { it.type == "upnp" }
        val p2p = t.any { it.type == "p2p" }
        y = line(guiGraphics, y, "hopline.invite.lan", if (lan) READY else NONE)
        y = line(guiGraphics, y, "hopline.invite.upnp", if (upnp) READY else if (s.upnpFinished) NONE else WAIT)
        y = line(guiGraphics, y, "hopline.invite.p2p", if (p2p) READY else if (s.p2pFinished) NONE else WAIT)
        y += 8
        guiGraphics.drawCenteredString(font, Component.translatable("hopline.invite.how"), cx, y, MUTED)
        guiGraphics.drawCenteredString(font, Component.translatable("hopline.invite.online"), cx, y + 12, MUTED)
    }

    private fun line(guiGraphics: GuiGraphics, y: Int, key: String, state: Int): Int {
        val (stateKey, color) = when (state) {
            READY -> "hopline.invite.ready" to GOOD
            WAIT -> "hopline.invite.waiting" to AMBER
            else -> "hopline.invite.unavailable" to MUTED
        }
        val text = Component.translatable(key).append(": ").append(Component.translatable(stateKey))
        guiGraphics.drawCenteredString(font, text, width / 2, y, color)
        return y + 12
    }

    override fun onClose() {
        Minecraft.getInstance().show(parent)
    }

    private companion object {
        const val MAX_SHOWN = 40
        const val READY = 0
        const val WAIT = 1
        const val NONE = 2
    }
}
