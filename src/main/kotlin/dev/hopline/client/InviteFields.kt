package dev.hopline.client

import dev.hopline.compat.cursorToEnd
import dev.hopline.compat.otherServerData
import dev.hopline.compat.show
import dev.hopline.compat.textFormatter
import dev.hopline.compat.toastSink
import dev.hopline.invite.InviteSchemes
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.components.Tooltip
import net.minecraft.client.gui.components.toasts.SystemToast
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.multiplayer.ServerData
import net.minecraft.client.multiplayer.ServerList
import net.minecraft.network.chat.Component

/**
 * Invite codes in vanilla's server screens, for every registered [dev.hopline.invite.InviteScheme]:
 * long, masked text boxes with a Show/Hide button, paste clean-up, entry names, and routing of
 * joins and status pings to the scheme. Called from Hopline's mixins.
 */
object InviteFields {
    private const val PARTIAL_INVITE_MIN_LENGTH = 48
    const val MAX_INVITE_LENGTH = 4096

    /** When true, invite fields show the full invite instead of masking its secret part. */
    @JvmStatic
    @Volatile
    var revealInvites: Boolean = false

    @JvmStatic
    fun isInvite(text: String?): Boolean = InviteSchemes.isInvite(text)

    /** Joins an invite entry through its scheme, or tells the player the code is not valid. */
    @JvmStatic
    fun join(parent: Screen, data: ServerData) {
        val scheme = InviteSchemes.find(data.ip)
        if (scheme == null || scheme.nameOf(data.ip.trim()) == null) {
            invalidToast()
            return
        }
        scheme.join(parent, data)
    }

    @JvmStatic
    @JvmOverloads
    fun ping(data: ServerData, onCompleted: Runnable? = null) {
        val scheme = InviteSchemes.find(data.ip) ?: return
        scheme.ping(data, onCompleted)
    }

    @JvmStatic
    internal fun invalidToast() {
        SystemToast.add(
            Minecraft.getInstance().toastSink,
            dev.hopline.compat.TOAST_PERIODIC,
            Component.translatable("hopline.serverlist.invalid_title"),
            Component.translatable("hopline.serverlist.invalid"),
        )
    }

    /** The Multiplayer screen opened: every scheme may add its entries. */
    @JvmStatic
    fun onServerListOpened(list: ServerList) {
        for (scheme in InviteSchemes.all()) {
            try {
                scheme.onServerListOpened(list)
            } catch (e: Exception) {
                dev.hopline.Hopline.LOG.warn("Invite scheme {} failed on the server list: {}", scheme.prefix, e.message)
            }
        }
    }

    @JvmStatic
    fun onEntryRemoved(data: ServerData) {
        InviteSchemes.find(data.ip)?.onEntryRemoved(data)
    }

    /**
     * Gives an invite entry the world's name when it was added with a generic one: menu mods name new
     * entries after the "address", which for an invite is just its prefix.
     */
    @JvmStatic
    fun nameInviteEntry(data: ServerData) {
        val scheme = InviteSchemes.find(data.ip) ?: return
        scheme.onEntryAdded(data)
        val rawName: String? = data.name // nullable on 1.21.1, non-null on newer mappings
        val name = rawName?.trim().orEmpty()
        val generic = name.isEmpty() ||
            name.equals(scheme.prefix.trimEnd(':'), ignoreCase = true) ||
            name == net.minecraft.client.resources.language.I18n.get("selectServer.defaultName")
        if (!generic) return
        scheme.nameOf(data.ip.trim())?.takeIf { it.isNotBlank() }?.let { data.name = it }
    }

    /** The world name inside an invite (for naming new entries), or null. */
    @JvmStatic
    fun nameOf(text: String?): String? {
        val trimmed = text?.trim() ?: return null
        return InviteSchemes.find(trimmed)?.nameOf(trimmed)
    }

    /** Adds an invite to the server list (reusing the open Multiplayer screen's list) and says what happened. */
    @JvmStatic
    fun addToList(mc: Minecraft, inviteText: String, parent: Screen? = null): Component {
        val trimmed = inviteText.trim()
        val name = nameOf(trimmed) ?: return Component.translatable("hopline.serverlist.invalid")
        val list = (parent as? net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen)?.servers
            ?: ServerList(mc).also { it.load() }
        for (i in 0 until list.size()) {
            if (list.get(i).ip == trimmed) return Component.translatable("hopline.serverlist.already", name)
        }
        list.add(otherServerData(name, trimmed), false)
        list.save()
        return Component.translatable("hopline.serverlist.added", name)
    }

    /** Prepares a vanilla server-address box for invites (long, masked) and returns its Show/Hide button. */
    @JvmStatic
    fun setupInviteField(box: EditBox, original: String?): Button {
        box.setMaxLength(MAX_INVITE_LENGTH)
        // Vanilla fills the box BEFORE our hook, while the limit is still 128 characters, so a saved
        // invite arrives cut off. Put the full saved value back.
        if (original != null && isInvite(original) && box.value != original) {
            box.value = original
        }
        // A prefilled invite is masked, so the player cannot see it is there: select it all, so typing
        // or pasting a new invite replaces it instead of being glued after it.
        if (isInvite(box.value)) {
            box.cursorToEnd()
            box.setHighlightPos(0)
        }
        box.textFormatter { visible, firstIndex ->
            net.minecraft.util.FormattedCharSequence.forward(
                maskedInvite(visible, firstIndex, box.value),
                net.minecraft.network.chat.Style.EMPTY,
            )
        }
        fun label() = Component.translatable(if (revealInvites) "hopline.serverlist.hide" else "hopline.serverlist.show")
        return Button.builder(label()) { btn ->
            revealInvites = !revealInvites
            btn.message = label()
        }
            .bounds(box.x + box.width + 4, box.y - (20 - box.height) / 2, 44, 20)
            .tooltip(Tooltip.create(Component.translatable("hopline.serverlist.reveal_tooltip")))
            .build()
    }

    /** Keeps only the invite when one was pasted after leftover text in [box]. */
    @JvmStatic
    fun stripBeforeInvite(box: EditBox) {
        val invite = InviteSchemes.trimToInvite(box.value) ?: return
        box.value = invite
    }

    /** Keeps the invite prefix visible and masks the rest (unless the reveal toggle is on). */
    @JvmStatic
    fun maskedInvite(visible: String, firstIndex: Int, value: String): String {
        if (revealInvites) return visible
        return alwaysMasked(visible, firstIndex, value)
    }

    /** Like [maskedInvite] but ignores the server list's Show toggle (the status screen never reveals, B51). */
    fun alwaysMasked(visible: String, firstIndex: Int, value: String): String {
        val trimmed = value.trim()
        val scheme = InviteSchemes.find(trimmed)
        // What is left of a partly deleted invite is still secret: no server address is this long
        // without a dot or a space.
        val partial = scheme == null && trimmed.length >= PARTIAL_INVITE_MIN_LENGTH && trimmed.none { it == '.' || it == ' ' }
        if (scheme == null && !partial) return visible
        val keep = scheme?.prefix?.length ?: 0
        val sb = StringBuilder(visible.length)
        for (i in visible.indices) {
            sb.append(if (firstIndex + i < keep) visible[i] else '*')
        }
        return sb.toString()
    }

    /** Opens [screen] (helper for schemes written in Java). */
    @JvmStatic
    internal fun open(screen: Screen) {
        Minecraft.getInstance().show(screen)
    }
}
