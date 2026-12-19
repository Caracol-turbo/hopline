package dev.hopline.skins

import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerPlayer

/** Host-side helpers to push [SkinPayload]s to connected players. */
internal object SkinNet {
    @JvmStatic
    fun send(player: ServerPlayer, p: SkinPayload) {
        dev.hopline.compat.sendCustomPayload(player, SkinPayload.ID, p, p::write)
    }

    @JvmStatic
    fun broadcast(server: MinecraftServer, p: SkinPayload) {
        server.playerList.players.forEach { send(it, p) }
    }
}
