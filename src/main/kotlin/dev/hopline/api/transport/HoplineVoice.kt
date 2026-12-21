package dev.hopline.api.transport

import dev.hopline.p2p.VoiceMod
import dev.hopline.p2p.VoiceMods
import dev.hopline.p2p.VoiceStatus
import dev.hopline.p2p.VoiceEndpointInternal

/** A voice mod's UDP server on the host. [mod] is "svc" or "plasmo" (more may come). */
data class VoiceEndpoint(val mod: String, val port: Int)

/** Voice chat helpers for add-on routes; no Minecraft classes. */
object HoplineVoice {
    /**
     * Host: the voice servers of the world shared on [gamePort] (empty without voice mods). An add-on route forwards
     * UDP for these ports the way it forwards the game's TCP port.
     */
    @JvmStatic
    fun hostEndpoints(gamePort: Int): List<VoiceEndpoint> =
        VoiceMods.hostEndpoints(gamePort).map { VoiceEndpoint(it.mod.id, it.port) }

    /** Guest: whether that voice mod is installed here (no point forwarding otherwise). */
    @JvmStatic
    fun installedLocally(mod: String): Boolean = VoiceMod.byId(mod)?.let { VoiceMods.installed(it) } ?: false

    /**
     * Host: report that one guest's voice for [mod] now runs (or stopped running) through your route [routeType]
     * (your [HoplineTransport.type]); the host's Voice row then shows e.g. "Simple Voice Chat (UDP 24454, 1 via Steam)".
     * Call once with active = true when the guest's voice bridge opens and once with false when it closes.
     */
    @JvmStatic
    fun reportHostBridge(mod: String, routeType: String, active: Boolean) {
        val m = VoiceMod.byId(mod) ?: return
        VoiceStatus.reportHostBridge(m, routeType, active)
    }

    /** Guest: report a voice bridge the add-on started/stopped, so the status screen shows it. */
    @JvmStatic
    fun reportGuestBridge(mod: String, port: Int, active: Boolean) {
        val m = VoiceMod.byId(mod) ?: return
        val without = VoiceStatus.guestBridges.filter { it.mod != m }
        VoiceStatus.guestBridges = if (active) without + VoiceEndpointInternal(m, port) else without
        if (active) {
            VoiceStatus.connectedAsGuest = true
            VoiceStatus.guestNoticePending = true
        }
    }
}
