package dev.hopline.p2p

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class RelayBackpressureTest {

    private val backpressure = RelayBackpressure(high = 192L * 1024, low = 64L * 1024)

    @Test
    fun `starts inactive and stays inactive up to the high-water mark`() {
        assertFalse(backpressure.active)

        backpressure.onQueued(192L * 1024)
        assertFalse(backpressure.active, "the high-water mark itself must not trigger backpressure")
    }

    @Test
    fun `activates above high and stays active until below low`() {
        backpressure.onQueued(192L * 1024 + 1)
        assertTrue(backpressure.active)

        // Draining to just above the low-water mark keeps it active (hysteresis).
        backpressure.onDrained(128L * 1024)
        assertTrue(backpressure.active)

        // Exactly on the low-water mark it is still active.
        backpressure.onDrained(1)
        assertTrue(backpressure.active, "the low-water mark itself must not clear backpressure")

        backpressure.onDrained(1)
        assertFalse(backpressure.active)
    }

    @Test
    fun `re-arms after clearing`() {
        backpressure.onQueued(200L * 1024)
        assertTrue(backpressure.active)
        backpressure.onDrained(192L * 1024)
        assertFalse(backpressure.active)

        backpressure.onQueued(192L * 1024 + 1)
        assertTrue(backpressure.active)
    }

    @Test
    fun `draining more than was queued never goes negative`() {
        backpressure.onQueued(200L * 1024)
        assertTrue(backpressure.active)
        backpressure.onDrained(1_000_000)
        assertFalse(backpressure.active)

        backpressure.onQueued(192L * 1024)
        assertFalse(backpressure.active, "the queued count must not have gone negative")
    }
}
