package dev.hopline.p2p

import dev.hopline.api.transport.Text

/** What voice chat does right now, for the status screen. */
internal object VoiceStatus {
    /** Host: endpoints being served. */
    @Volatile var hosting: List<VoiceEndpointInternal> = emptyList()

    /** Guest: bridges started (mod to local port). */
    @Volatile var guestBridges: List<VoiceEndpointInternal> = emptyList()

    /** Guest: bridges that could not start because the local UDP port was taken. */
    @Volatile var guestFailed: List<VoiceEndpointInternal> = emptyList()

    /** Guest: a chat line about voice is due once the player is in the world. */
    @Volatile var guestNoticePending: Boolean = false

    /** The guest's voice line to print once in chat, or null (nothing due, or no voice mod installed here). */
    fun takeGuestNotice(installedLocally: (VoiceMod) -> Boolean = VoiceMods::installed): Text? {
        if (!guestNoticePending) return null
        guestNoticePending = false
        val text = line(installedLocally) ?: return null
        return if (text.key == "hopline.status.voice.none") null else text
    }

    fun line(installedLocally: (VoiceMod) -> Boolean = VoiceMods::installed): Text? {
        if (VoiceMod.entries.none(installedLocally)) return Text("hopline.status.voice.none")
        val parts = ArrayList<String>()
        val host = hosting
        val guest = guestBridges
        if (host.isNotEmpty()) {
            host.forEach { parts.add("${it.mod.displayName} (UDP ${it.port})") }
        } else if (guest.isNotEmpty() || connectedAsGuest) {
            for (mod in VoiceMod.entries) {
                val failed = guestFailed.firstOrNull { it.mod == mod }
                if (guest.any { it.mod == mod }) {
                    parts.add("${mod.displayName} \u2714")
                } else if (failed != null) {
                    parts.add("${mod.displayName}: UDP ${failed.port} busy here")
                } else if (installedLocally(mod)) {
                    parts.add("${mod.displayName}: host has none")
                }
            }
        }
        if (parts.isEmpty()) return null
        return Text("hopline.status.voice.list", listOf(parts.joinToString(", ")))
    }

    /** True when a guest session started (even if no bridge came up), set by the client. */
    @Volatile var connectedAsGuest: Boolean = false
}
