package dev.hopline.client.ui

import dev.hopline.HookRegistration
import dev.hopline.Hopline
import dev.hopline.client.HoplineClient
import dev.hopline.client.InviteFields
import dev.hopline.compat.currentScreen
import dev.hopline.compat.openLink
import dev.hopline.compat.show
import dev.hopline.host.HoplineHost
import dev.hopline.players.HoplinePlayers
import dev.hopline.update.UpdateChecker
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.Tooltip
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component

/**
 * "Invite friends": the world's `hop1:` code (masked unless revealed), a Copy button, and whether each
 * way in is ready. The code is copied automatically once the internet path (P2P) is ready.
 * At the very top, when the update check found a newer Hopline, a notice offers the release notes
 * ("What's new") and "Ignore this version".
 */
internal class InviteScreen(private val parent: Screen?) : HoplineScreen(Component.translatable("hopline.invite.title")) {
    private var copiedCode: String? = null
    private var autoCopied = false
    private var updateListener: HookRegistration? = null

    override fun init() {
        val update = UpdateChecker.availableFor(HOPLINE_ID)
        val shift = if (update != null) NOTICE_SHIFT else 0
        val cx = width / 2
        if (updateListener == null) {
            updateListener = UpdateChecker.addListener {
                if (Minecraft.getInstance().currentScreen === this) rebuildWidgets()
            }
        }
        if (update != null) {
            addRenderableWidget(Button.builder(Component.translatable("hopline.update.notes")) { openNotes(update) }
                .bounds(cx - NOTICE_HALF, NOTICE_BUTTON_Y, NOTICE_BUTTON_W, NOTICE_BUTTON_H).build())
            addRenderableWidget(Button.builder(Component.translatable("hopline.update.ignore")) {
                UpdateChecker.dismiss(update.modId, update.release.version)
                rebuildWidgets()
            }.bounds(cx + NOTICE_GAP / 2, NOTICE_BUTTON_Y, NOTICE_BUTTON_W, NOTICE_BUTTON_H).build())
        }
        addRenderableWidget(Button.builder(Component.translatable("hopline.invite.copy")) { copy() }
            .bounds(cx - 154, height - 52 + shift, 100, 20).build())
        addRenderableWidget(Button.builder(revealLabel()) { btn ->
            InviteFields.revealInvites = !InviteFields.revealInvites
            btn.message = revealLabel()
        }.bounds(cx - 50, height - 52 + shift, 100, 20).build())
        addRenderableWidget(Button.builder(Component.translatable("gui.done")) { onClose() }
            .bounds(cx + 54, height - 52 + shift, 100, 20).build())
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
                }.bounds(cx - 154, height - 76 + shift, 308, 20)
                    .tooltip(Tooltip.create(Component.translatable("hopline.invite.offline.tooltip")))
                    .build()
            )
        }
    }

    private fun openNotes(update: UpdateChecker.Update) {
        try {
            openLink(update.release.url)
        } catch (e: Exception) {
            Hopline.LOG.warn("Hopline: could not open {}: {}", update.release.url, e.message)
        }
    }

    /** Label saying whether non-premium (offline) friends may join ([allowed]). */
    private fun offlineLabel(allowed: Boolean): Component =
        Component.translatable(if (allowed) "hopline.invite.offline.on" else "hopline.invite.offline.off")

    private fun revealLabel(): Component =
        Component.translatable(if (InviteFields.revealInvites) "hopline.serverlist.hide" else "hopline.serverlist.show")

    private fun copy() {
        val session = HoplineHost.current() ?: return
        val code = session.inviteCode() ?: return
        session.markInviteShared()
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
        val update = UpdateChecker.availableFor(HOPLINE_ID)
        if (update != null) {
            guiGraphics.drawCenteredString(
                font,
                Component.translatable("hopline.update.available", update.displayName, update.release.version, update.installed),
                cx, NOTICE_TEXT_Y, NOTICE,
            )
        }
        var y = CONTENT_Y + if (update != null) NOTICE_SHIFT else 0
        guiGraphics.drawCenteredString(font, title, cx, y, TEXT)
        y += 16
        val s = HoplineHost.current()
        if (s == null) {
            guiGraphics.drawCenteredString(font, Component.translatable("hopline.invite.not_sharing"), cx, y, ERROR)
            return
        }
        guiGraphics.drawCenteredString(font, Component.literal(s.worldName), cx, y, MUTED)
        y += 16
        val code = s.inviteCode()
        if (code != null && InviteFields.revealInvites) s.markInviteShared()
        val shown = when {
            code == null -> Component.translatable("hopline.invite.preparing")
            else -> Component.literal(InviteFields.maskedInvite(code.take(MAX_SHOWN), 0, code) + if (code.length > MAX_SHOWN) "…" else "")
        }
        guiGraphics.drawCenteredString(font, shown, cx, y, TEXT)
        y += 12
        if (code != null && code == copiedCode) {
            guiGraphics.drawCenteredString(font, Component.translatable("hopline.invite.copied"), cx, y, GOOD)
        } else if (code != null && copiedCode != null) {
            guiGraphics.drawCenteredString(font, Component.translatable("hopline.invite.changed"), cx, y, AMBER)
        }
        y += 18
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

    override fun removed() {
        super.removed()
        updateListener?.close()
        updateListener = null
    }

    override fun onClose() {
        Minecraft.getInstance().show(parent)
    }

    private companion object {
        const val MAX_SHOWN = 40
        const val READY = 0
        const val WAIT = 1
        const val NONE = 2

        const val HOPLINE_ID = "hopline"

        // Layout (GUI pixels). Base content starts at y = 30; the update notice sits at y = 6 with
        // its buttons at y = 17..37, so with the notice everything shifts down by 10 px (3 px gap
        // below the buttons). Text lines (font height 9): title, world (+16), code (+16), copied
        // (+12), 3 transport lines (+18, then +12 each), gap 8, how (+12), online (+12). The
        // "Non-premium friends" button is at height - 76 + shift (20 tall, 4 px above the bottom
        // row at height - 52 + shift). With the notice, text ends at y = 167, the button spans
        // 174..194 and the bottom row 198..218, so at 854x480 scaled by 2 (427x240 GUI) nothing
        // overlaps; at 1080p the bottom rows stay anchored to the bottom.
        const val CONTENT_Y = 30
        const val NOTICE_SHIFT = 10
        const val NOTICE_TEXT_Y = 6
        const val NOTICE_BUTTON_Y = 17
        const val NOTICE_BUTTON_W = 100
        const val NOTICE_BUTTON_H = 20
        const val NOTICE_GAP = 8
        const val NOTICE_HALF = NOTICE_BUTTON_W + NOTICE_GAP / 2
        const val NOTICE = 0xFFFFE58C.toInt()
    }
}
