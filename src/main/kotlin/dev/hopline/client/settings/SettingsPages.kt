package dev.hopline.client.settings

import dev.hopline.HookRegistration
import dev.hopline.client.ui.HoplineSettingsScreen
import dev.hopline.compat.show
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import java.util.concurrent.CopyOnWriteArrayList

/** A page another mod adds to Hopline's settings screen: shown as a button that opens [open]'s screen. */
interface SettingsPage {
    val id: String
    /** Lower first. */
    val order: Int
    fun title(): Component
    /** Optional one-line description shown as the button's tooltip. */
    fun description(): Component? = null
    fun open(parent: Screen): Screen
}

/** Registry of the pages other mods add to Hopline's settings screen. */
object SettingsPages {
    private val pages = CopyOnWriteArrayList<SettingsPage>()
    private val lock = Any()

    /** Registers [page]; re-registering the same id replaces the old one. Closing the handle removes it. */
    @JvmStatic
    fun register(page: SettingsPage): HookRegistration {
        synchronized(lock) {
            pages.removeIf { it.id == page.id }
            pages.add(page)
        }
        return HookRegistration {
            synchronized(lock) {
                pages.removeIf { it === page }
            }
        }
    }

    /** Registered pages sorted by order, then by id. */
    @JvmStatic
    fun sorted(): List<SettingsPage> =
        pages.toTypedArray().sortedWith(compareBy<SettingsPage> { it.order }.thenBy { it.id })
}

/** Opens Hopline's settings screen. Client thread. */
object HoplineSettings {
    @JvmStatic
    fun open(parent: Screen?) {
        Minecraft.getInstance().show(HoplineSettingsScreen(parent))
    }
}
