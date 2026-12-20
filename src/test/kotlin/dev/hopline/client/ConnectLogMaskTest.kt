package dev.hopline.client

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ConnectLogMaskTest {
    @Test
    fun `drops vanilla's connect line once while a Hopline join is armed`() {
        assertFalse(ConnectLogMask.shouldDrop("Connecting to {}, {}", now = Long.MAX_VALUE))
        ConnectLogMask.arm("192.168.1.42", 25565)
        assertFalse(ConnectLogMask.shouldDrop("Some other line {}"))
        assertTrue(ConnectLogMask.shouldDrop("Connecting to {}, {}"))
        // One-shot: the next connection to another server logs normally.
        assertFalse(ConnectLogMask.shouldDrop("Connecting to {}, {}"))
    }

    @Test
    fun `the logged address never shows the full IP`() {
        val shown = ConnectLogMask.masked("192.168.1.42", 25565)
        assertFalse(shown.contains("192.168.1.42"), shown)
        assertFalse(ConnectLogMask.masked("2001:db8:1234:5678::1", 25565).contains("5678::1"))
    }
}
