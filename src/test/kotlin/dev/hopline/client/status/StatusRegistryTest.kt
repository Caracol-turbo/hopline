package dev.hopline.client.status

import dev.hopline.HookRegistration
import dev.hopline.client.ui.InfoColumns
import net.minecraft.network.chat.Component
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class StatusRegistryTest {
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

    private fun source(active: () -> Boolean, name: String = "source") = object : HostStatusSource {
        override fun isActive(): Boolean = active()
        override fun routes(): List<String> = emptyList()
        override fun players(): List<StatusPlayer> = emptyList()
        override fun inviteCode(): String? = name
    }

    private fun section(
        id: String,
        order: Int,
        visible: () -> Boolean = { true },
        column: StatusColumn = StatusColumn.LEFT,
    ) = object : StatusSectionProvider {
        override val id: String = id
        override val order: Int = order
        override val column: StatusColumn = column
        override fun visible(): Boolean = visible()
        override fun title(): Component = Component.literal(id)
        override fun draw(cols: InfoColumns) {}
    }

    @Test
    fun `no active source gives null`() {
        assertNull(HostStatusSources.active())
    }

    @Test
    fun `newest active source wins and closing it falls back to the older one`() {
        val first = keep(HostStatusSources.register(source({ true }, "first")))
        val second = keep(HostStatusSources.register(source({ true }, "second")))

        assertEquals("second", HostStatusSources.active()?.inviteCode())

        second.close()
        assertEquals("first", HostStatusSources.active()?.inviteCode())

        first.close()
        assertNull(HostStatusSources.active())
    }

    @Test
    fun `an inactive newest source is skipped`() {
        keep(HostStatusSources.register(source({ true }, "healthy")))
        keep(HostStatusSources.register(source({ false }, "inactive")))

        assertEquals("healthy", HostStatusSources.active()?.inviteCode())
    }

    @Test
    fun `a throwing source counts as inactive and the next one is asked`() {
        keep(HostStatusSources.register(source({ true }, "healthy")))
        keep(HostStatusSources.register(source({ throw IllegalStateException("boom") }, "throwing")))

        assertEquals("healthy", HostStatusSources.active()?.inviteCode())
    }

    @Test
    fun `closing twice is harmless`() {
        val registration = keep(HostStatusSources.register(source({ true }, "only")))
        registration.close()
        registration.close()
        assertNull(HostStatusSources.active())
    }

    @Test
    fun `sections are sorted by order then id`() {
        keep(StatusSections.register(section("b", 10)))
        keep(StatusSections.register(section("z", 5)))
        keep(StatusSections.register(section("a", 10)))

        assertEquals(
            listOf("z", "a", "b"),
            StatusSections.visibleSorted().map { it.id },
        )
    }

    @Test
    fun `registering the same id replaces the old section`() {
        val old = keep(StatusSections.register(section("players", 200)))
        keep(StatusSections.register(section("players", 1)))

        val visible = StatusSections.visibleSorted()
        assertEquals(1, visible.size)
        assertEquals(1, visible[0].order)

        // The replaced registration must not remove its replacement.
        old.close()
        assertEquals(1, StatusSections.visibleSorted().size)
    }

    @Test
    fun `closing the registration removes the section`() {
        val registration = keep(StatusSections.register(section("players", 200)))
        assertEquals(listOf("players"), StatusSections.visibleSorted().map { it.id })

        registration.close()
        registration.close()
        assertTrue(StatusSections.visibleSorted().isEmpty())
    }

    @Test
    fun `invisible and throwing sections are skipped`() {
        keep(StatusSections.register(section("shown", 1)))
        keep(StatusSections.register(section("hidden", 2, visible = { false })))
        keep(StatusSections.register(section("throwing", 3, visible = { throw IllegalStateException("boom") })))

        assertEquals(listOf("shown"), StatusSections.visibleSorted().map { it.id })
    }

    @Test
    fun `section defaults are left column, visible and no buttons`() {
        val plain = section("plain", 0)
        assertEquals(StatusColumn.LEFT, plain.column)
        assertTrue(plain.visible())
        assertTrue(plain.buttons().isEmpty())

        val right = section("right", 0, column = StatusColumn.RIGHT)
        assertSame(StatusColumn.RIGHT, right.column)
    }
}
