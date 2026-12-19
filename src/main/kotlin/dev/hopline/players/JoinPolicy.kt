package dev.hopline.players

import dev.hopline.compat.setOnlineLookups
import dev.hopline.skins.SkinSettings
import net.minecraft.server.MinecraftServer

/** How the shared world treats joining players. onlineMode=false lets non-premium (offline) accounts join. */
data class JoinPolicy(
    val onlineMode: Boolean = false,
    val passwordsEnabled: Boolean = false,
    val skins: SkinSettings = SkinSettings(),
) {
    companion object {
        /** Exactly what PermaLAN's WorldSettingsApplier did. */
        @JvmStatic
        fun applyOnlineMode(server: MinecraftServer, onlineMode: Boolean) {
            server.setUsesAuthentication(onlineMode)
            setOnlineLookups(server, onlineMode)
        }
    }
}
