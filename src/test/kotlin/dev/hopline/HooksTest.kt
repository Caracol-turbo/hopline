package dev.hopline

import dev.hopline.players.AuthContext
import dev.hopline.players.HookListeners
import dev.hopline.players.PlayerHooks
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.assertEquals
import kotlin.test.assertNull

class HooksTest {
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

    @Test
    fun `the most recently registered auth provider is asked first`() {
        keep(PlayerHooks.registerAuthContext { AuthContext("first", true) })
        assertEquals(AuthContext("first", true), PlayerHooks.authContext())

        val second = keep(PlayerHooks.registerAuthContext { AuthContext("second", false) })
        assertEquals(AuthContext("second", false), PlayerHooks.authContext())

        second.close()
        assertEquals(AuthContext("first", true), PlayerHooks.authContext())
    }

    @Test
    fun `an auth provider returning null falls through to the next one`() {
        keep(PlayerHooks.registerAuthContext { AuthContext("healthy", true) })
        keep(PlayerHooks.registerAuthContext { null })
        assertEquals(AuthContext("healthy", true), PlayerHooks.authContext())
    }

    @Test
    fun `a throwing auth provider is skipped and the next one is asked`() {
        keep(PlayerHooks.registerAuthContext { AuthContext("healthy", true) })
        keep(PlayerHooks.registerAuthContext { throw IllegalStateException("boom") })
        assertEquals(AuthContext("healthy", true), PlayerHooks.authContext())
    }

    @Test
    fun `closing twice removes the provider once and falls back to Hopline`() {
        val registration = keep(PlayerHooks.registerAuthContext { AuthContext("temp", true) })
        assertEquals(AuthContext("temp", true), PlayerHooks.authContext())

        registration.close()
        registration.close()
        // No shared world is active in a unit test, so Hopline's own provider yields null.
        assertNull(PlayerHooks.authContext())
    }

    @Test
    fun `every joined listener runs and a throwing one does not stop the others`() {
        val listeners = CopyOnWriteArrayList<(String) -> Unit>()
        val calls = ArrayList<String>()
        val errors = ArrayList<String>()
        val first = HookListeners.register(listeners) { calls.add("first:$it") }
        HookListeners.register(listeners) { throw IllegalStateException("boom") }
        HookListeners.register(listeners) { calls.add("third:$it") }

        HookListeners.forEach(listeners, "player") { errors.add(it.message ?: "") }
        assertEquals(listOf("first:player", "third:player"), calls)
        assertEquals(listOf("boom"), errors)

        first.close()
        first.close()
        calls.clear()
        errors.clear()
        HookListeners.forEach(listeners, "player") { errors.add(it.message ?: "") }
        assertEquals(listOf("third:player"), calls)
        assertEquals(listOf("boom"), errors)
    }

    @Test
    fun `closing a joined player listener twice is harmless`() {
        val registration = keep(PlayerHooks.registerPlayerJoined { })
        registration.close()
        registration.close()
    }

    @Test
    fun `closing an invite hook registration twice is harmless`() {
        val registration = keep(HoplineHooks.registerInviteHandledElsewhere { false })
        registration.close()
        registration.close()
    }
}
