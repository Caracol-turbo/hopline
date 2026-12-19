package dev.hopline

import net.minecraft.client.server.IntegratedServer
import java.util.concurrent.CopyOnWriteArrayList

/** Ways for a mod built on Hopline (e.g. PermaLAN) to take over parts of Hopline's own flow. */
object HoplineHooks {
    private val handledElsewhere = CopyOnWriteArrayList<(IntegratedServer) -> Boolean>()

    /**
     * A mod that shares some worlds its own way (e.g. PermaLAN: permanent worlds). Hopline then hides
     * "Invite friends" for those worlds and `/hopline invite` points there. Called on the client thread.
     */
    @JvmStatic
    fun registerInviteHandledElsewhere(test: (IntegratedServer) -> Boolean): HookRegistration {
        handledElsewhere.add(test)
        return HookRegistration { handledElsewhere.remove(test) }
    }

    /** True when any registered mod handles [server]; a listener that throws counts as false (logged once per call). */
    @JvmStatic
    fun inviteHandledElsewhere(server: IntegratedServer): Boolean = handledElsewhere.any { t ->
        try {
            t(server)
        } catch (e: Throwable) {
            Hopline.LOG.warn("Hopline hook failed: {}", e.toString())
            false
        }
    }

    /** True while Hopline itself opens the world to LAN for an invite (so other mods need not prompt; read-only for other mods). */
    @JvmStatic
    @Volatile
    var openingLanForInvite: Boolean = false
        internal set
}
