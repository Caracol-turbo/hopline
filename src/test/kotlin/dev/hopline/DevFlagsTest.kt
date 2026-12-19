package dev.hopline

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DevFlagsTest {

    /** Sets [properties] (null clears) for the duration of [block] and restores the old values. */
    private fun withProperties(properties: Map<String, String?>, block: () -> Unit) {
        val previous = properties.keys.associateWith { System.getProperty(it) }
        try {
            for ((name, value) in properties) {
                if (value == null) System.clearProperty(name) else System.setProperty(name, value)
            }
            block()
        } finally {
            for ((name, value) in previous) {
                if (value == null) System.clearProperty(name) else System.setProperty(name, value)
            }
        }
    }

    @Test
    fun `old name is used when the new one is unset`() = withProperties(
        mapOf(
            "hopline.transports" to null,
            "permalan.transports" to "upnp,p2p",
            "hopline.host.transports" to null,
            "permalan.host.transports" to "p2p",
        ),
    ) {
        assertEquals("upnp,p2p", DevFlags.prop("hopline.transports", "permalan.transports"))
        assertEquals(setOf("upnp", "p2p"), DevFlags.typeList(DevFlags.GUEST_TRANSPORTS))
        assertEquals(setOf("p2p"), DevFlags.typeList(DevFlags.HOST_TRANSPORTS))
    }

    @Test
    fun `new name wins over the old one`() = withProperties(
        mapOf(
            "hopline.transports" to "lan",
            "permalan.transports" to "upnp,p2p",
            "hopline.host.transports" to "p2p",
            "permalan.host.transports" to "upnp",
        ),
    ) {
        assertEquals("lan", DevFlags.prop("hopline.transports", "permalan.transports"))
        assertEquals(setOf("lan"), DevFlags.typeList(DevFlags.GUEST_TRANSPORTS))
        assertEquals(setOf("p2p"), DevFlags.typeList(DevFlags.HOST_TRANSPORTS))
    }

    @Test
    fun `nothing set gives null`() = withProperties(
        mapOf(
            "hopline.transports" to null,
            "permalan.transports" to null,
            "hopline.host.transports" to null,
            "permalan.host.transports" to null,
        ),
    ) {
        assertNull(DevFlags.prop("hopline.transports", "permalan.transports"))
        assertNull(DevFlags.prop("hopline.host.transports", "permalan.host.transports"))
        assertNull(DevFlags.typeList(DevFlags.GUEST_TRANSPORTS))
        assertNull(DevFlags.typeList(DevFlags.HOST_TRANSPORTS))
    }

    @Test
    fun `old ntfy base name is used when the new one is unset`() = withProperties(
        mapOf(
            "hopline.ntfy.base" to null,
            "permalan.ntfy.base" to "https://ntfy.example.org",
        ),
    ) {
        assertEquals(
            "https://ntfy.example.org",
            DevFlags.prop("hopline.ntfy.base", "permalan.ntfy.base"),
        )
        // A second call returns the same value: the warning is logged only once per name.
        assertEquals(
            "https://ntfy.example.org",
            DevFlags.prop("hopline.ntfy.base", "permalan.ntfy.base"),
        )
    }
}
