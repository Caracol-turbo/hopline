package dev.hopline

import net.minecraft.client.server.IntegratedServer

/** Ways for a mod built on Hopline (PermaLAN) to take over parts of Hopline's own flow. */
object HoplineHooks {
    /**
     * True when another mod already shares [server] its own way (PermaLAN: a permanent world): Hopline
     * then hides its "Invite friends" button and `/hopline invite` points there.
     */
    @JvmStatic
    @Volatile
    var inviteHandledElsewhere: (IntegratedServer) -> Boolean = { false }

    /** True while Hopline itself opens the world to LAN for an invite (so other mods need not prompt). */
    @JvmStatic
    @Volatile
    var openingLanForInvite: Boolean = false
        internal set
}
