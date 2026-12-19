package dev.hopline.client

import dev.hopline.client.ui.HoplineJoinScreen
import dev.hopline.compat.markPinged
import dev.hopline.compat.mcProtocolVersion
import dev.hopline.compat.mcVersionName
import dev.hopline.compat.show
import dev.hopline.invite.HopInviteCodec
import dev.hopline.invite.InviteScheme
import net.minecraft.ChatFormatting
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.multiplayer.ServerData
import net.minecraft.network.chat.Component

/** Hopline's own `hop1:` invites. */
internal object HopScheme : InviteScheme {
    override val prefix: String = HopInviteCodec.PREFIX

    override fun nameOf(text: String): String? = HopInviteCodec.decode(text)?.name?.ifBlank { "Hopline" }

    override fun join(parent: Screen, data: ServerData) {
        val invite = HopInviteCodec.decode(data.ip)
        if (invite == null) {
            InviteFields.invalidToast()
            return
        }
        Minecraft.getInstance().show(HoplineJoinScreen(parent, invite))
    }

    /** No status to ask without connecting: the entry just says it is a Hopline invite. */
    override fun ping(data: ServerData, onCompleted: Runnable?) {
        val valid = HopInviteCodec.decode(data.ip) != null
        Minecraft.getInstance().execute {
            data.motd = if (valid) {
                Component.translatable("hopline.serverlist.motd").withStyle(ChatFormatting.GRAY)
            } else {
                Component.translatable("hopline.serverlist.invalid").withStyle(ChatFormatting.RED)
            }
            data.status = Component.literal("Hopline")
            data.playerList = emptyList()
            data.version = Component.literal(mcVersionName())
            data.protocol = mcProtocolVersion()
            data.ping = 0L
            markPinged(data)
            onCompleted?.run()
        }
    }
}
