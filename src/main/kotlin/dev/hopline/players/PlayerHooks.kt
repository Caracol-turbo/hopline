package dev.hopline.players

import net.minecraft.server.level.ServerPlayer

data class AuthContext(val worldKey: String, val passwordsEnabled: Boolean)

object PlayerHooks {
    /** The hosted world's auth domain; PermaLAN replaces it with its cloud id + world settings. */
    @JvmStatic
    @Volatile
    var authContext: () -> AuthContext? = {
        HoplinePlayers.current()?.let { AuthContext(it.worldKey, it.policy.passwordsEnabled) }
    }

    /** Called after a player joined the hosted world (server thread). */
    @JvmStatic
    @Volatile
    var onPlayerJoined: (ServerPlayer) -> Unit = {}
}
