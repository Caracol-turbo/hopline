package dev.hopline.client.settings

import dev.hopline.HookRegistration
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SettingsPagesTest {
    private val registrations = ArrayList<HookRegistration>()

    private fun keep(registration: HookRegistration): HookRegistration {
        registrations.add(registration)
        return registration
    }

    @AfterEach
    fun closeRegistrations() {
        for (registration in registrations) registration.close()
        registrations.clear()
    }

    private fun page(id: String, order: Int) = object : SettingsPage {
        override val id: String = id
        override val order: Int = order
        override fun title(): Component = Component.literal(id)
        override fun open(parent: Screen): Screen = parent
    }

    @Test
    fun `pages are sorted by order then id`() {
        keep(SettingsPages.register(page("b", 10)))
        keep(SettingsPages.register(page("z", 5)))
        keep(SettingsPages.register(page("a", 10)))

        assertEquals(listOf("z", "a", "b"), SettingsPages.sorted().map { it.id })
    }

    @Test
    fun `registering the same id replaces the old page`() {
        val old = keep(SettingsPages.register(page("cloud", 200)))
        keep(SettingsPages.register(page("cloud", 1)))

        val sorted = SettingsPages.sorted()
        assertEquals(1, sorted.size)
        assertEquals(1, sorted[0].order)

        // The replaced registration must not remove its replacement.
        old.close()
        assertEquals(1, SettingsPages.sorted().size)
    }

    @Test
    fun `closing the registration removes the page`() {
        val registration = keep(SettingsPages.register(page("cloud", 200)))
        assertEquals(listOf("cloud"), SettingsPages.sorted().map { it.id })

        registration.close()
        registration.close()
        assertTrue(SettingsPages.sorted().isEmpty())
    }
}
