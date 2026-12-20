package dev.hopline.client.status

import dev.hopline.client.ui.InfoColumns
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component

/** One player row of the status screen. [route] is already translated for display; [rttMs] null when unknown. */
data class StatusPlayer(val name: String, val route: String, val rttMs: Int? = null)

/** What the mod hosting the current world exposes to Hopline's status screen. Called on the client thread. */
interface HostStatusSource {
    /** True while this source owns the shared world that is running now. */
    fun isActive(): Boolean

    /** Display names of the routes offered to guests right now (e.g. "LAN", "P2P"); empty when none. */
    fun routes(): List<String>

    /** Players in the world, the host included. */
    fun players(): List<StatusPlayer>

    /** The Hopline invite code to show and copy, or null when this source shares the world its own way. */
    fun inviteCode(): String? = null

    /** Called when the status screen copies [inviteCode] or shows it unmasked; reading the code alone is not sharing. */
    fun onInviteShared() {}
}

/**
 * A button a section adds to the status screen's bottom row. [label] and [active] are asked again
 * every tick and after each press, so a toggle can update its text and enabled state. [onPress]
 * gets the status screen (to use as parent).
 */
class StatusButton(
    val label: () -> Component,
    val active: () -> Boolean = { true },
    val onPress: (Screen) -> Unit,
) {
    /** Button with a fixed [label] that is always enabled. */
    constructor(label: Component, onPress: (Screen) -> Unit) : this({ label }, { true }, onPress)
}

/** Which column a section prefers when the screen is wide enough for two. */
enum class StatusColumn {
    /** Drawn in the left column. */
    LEFT,

    /** Drawn in the right column. */
    RIGHT,
}

/**
 * A section of the status screen. Lower [order] is drawn first; Hopline's own use 0 (invite),
 * 100 (connection), 200 (players).
 */
interface StatusSectionProvider {
    /** Unique id of the section; registering another provider with the same id replaces this one. */
    val id: String

    /** Position among the sections; lower is drawn first. */
    val order: Int

    /** Column the section prefers when the screen is wide enough for two. */
    val column: StatusColumn get() = StatusColumn.LEFT

    /** False hides the section from the status screen. */
    fun visible(): Boolean = true

    /** Header shown above the rows. */
    fun title(): Component

    /** Draws the rows; `cols.gg` may be null during the measuring pass, InfoColumns handles that. */
    fun draw(cols: InfoColumns)

    /** Buttons the section adds to the status screen's bottom row. */
    fun buttons(): List<StatusButton> = emptyList()
}
