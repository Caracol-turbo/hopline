package dev.hopline.client

import dev.hopline.compat.longToast
import dev.hopline.compat.currentScreen
import dev.hopline.compat.toastSink
import dev.hopline.Hopline
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.components.toasts.SystemToast
import net.minecraft.client.gui.screens.TitleScreen
import net.minecraft.network.chat.Component

/**
 * Other installed mods that do not mix well with Hopline. Players may install whatever they like:
 * this only tells them once per launch, on the title screen, what to expect and what to remove.
 */
internal object ModConflicts {
    /** Mods that also open the world to other players (LAN settings, own relay or friends hosting). */
    private val LAN_MANAGERS = linkedMapOf(
        "customlan" to "Custom LAN",
        "mcwifipnp" to "LAN World Plug-n-Play",
        "world-host" to "World Host",
        "essential-container" to "Essential",
    )

    fun lanManagers(ids: Set<String>): List<String> = LAN_MANAGERS.filterKeys { it in ids }.values.toList()

    private fun installedIds(): Set<String> = try {
        Hopline.modListProvider().map { it.substringBefore('@') }.toSet()
    } catch (_: Exception) {
        emptySet()
    }

    private var shown = false

    /** Called every client tick; shows the warnings the first time the title screen is up. */
    fun tick(mc: Minecraft) {
        if (shown || mc.currentScreen !is TitleScreen) return
        shown = true
        val ids = installedIds()
        val managers = lanManagers(ids)
        if (managers.isNotEmpty()) {
            Hopline.LOG.warn("Other mods that open the world to other players are installed: {}", managers)
            mc.longToast(
                    dev.hopline.compat.TOAST_PERIODIC,
                    Component.translatable("hopline.conflicts.lan.title"),
                    Component.translatable("hopline.conflicts.lan.body", managers.joinToString(", ")),
            )
        }
    }
}
