package dev.hopline.invite

import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.multiplayer.ServerData
import net.minecraft.client.multiplayer.ServerList
import java.util.concurrent.CopyOnWriteArrayList

/**
 * One kind of invite code that can be pasted where vanilla expects a server address (Direct
 * Connection, Add/Edit Server). Hopline registers `hop1:`; mods built on Hopline (PermaLAN:
 * `permalan1:`) register their own. Hopline's mixins handle masking, pasting and the server list,
 * and hand joining and status pings to the scheme.
 */
interface InviteScheme {
    /** Code prefix including the colon, e.g. "hop1:". */
    val prefix: String

    /** The world name carried by a valid invite, or null when [text] is not a valid invite. */
    fun nameOf(text: String): String?

    /** The player chose to join [data] (its ip is an invite of this scheme). Runs on the render thread. */
    fun join(parent: Screen, data: ServerData)

    /** Fills [data]'s MOTD/status for the server list instead of a vanilla ping. */
    fun ping(data: ServerData, onCompleted: Runnable?)

    /** An entry with this scheme's invite is being added to the server list. */
    fun onEntryAdded(data: ServerData) {}

    /** The player deleted an entry with this scheme's invite. */
    fun onEntryRemoved(data: ServerData) {}

    /** The Multiplayer screen opened with [list]: add entries if the scheme keeps any. */
    fun onServerListOpened(list: ServerList) {}
}

object InviteSchemes {
    private val schemes = CopyOnWriteArrayList<InviteScheme>()

    /** Adds [scheme]; a scheme with the same prefix is replaced. */
    @JvmStatic
    fun register(scheme: InviteScheme) {
        schemes.removeIf { it.prefix == scheme.prefix }
        schemes.add(scheme)
    }

    @JvmStatic
    fun all(): List<InviteScheme> = schemes.toList()

    /** The scheme whose prefix [text] starts with (ignoring spaces around it), or null. */
    @JvmStatic
    fun find(text: String?): InviteScheme? {
        val trimmed = text?.trim() ?: return null
        return schemes.firstOrNull { trimmed.startsWith(it.prefix) }
    }

    @JvmStatic
    fun isInvite(text: String?): Boolean = find(text) != null

    /**
     * Cuts a pasted invite out of a box that already held text ("localhosthop1:..."): returns the
     * invite part, or null when [text] has no invite or already starts with it. The last invite wins.
     */
    @JvmStatic
    fun trimToInvite(text: String): String? {
        val start = schemes.maxOfOrNull { text.lastIndexOf(it.prefix) } ?: return null
        if (start <= 0) return null
        return text.substring(start).trim()
    }
}
