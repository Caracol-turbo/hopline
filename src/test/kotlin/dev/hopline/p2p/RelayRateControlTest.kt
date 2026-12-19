package dev.hopline.p2p

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class RelayRateControlTest {

    private var now = 0L
    private val control = RelayRateControl({ now })

    @Test
    fun `halves down to 0_75 and never below`() {
        assertEquals(1.0, control.factor(), 1e-9)

        control.onLimited(true)
        assertEquals(0.75, control.factor(), 1e-9, "0.5 halved is below the 0.75 floor, so the first signal lands on it")

        control.onLimited(true)
        assertEquals(0.75, control.factor(), 1e-9, "repeated limited signals must not go below the floor")

        now = 5_000L
        control.onLimited(true)
        assertEquals(0.75, control.factor(), 1e-9, "repeated limited signals must not go below the floor")

        repeat(5) { control.onLimited(true) }
        assertEquals(0.75, control.factor(), 1e-9)
    }

    @Test
    fun `does not recover while still limited`() {
        control.onLimited(true)
        control.onLimited(true)
        now = 60_000L
        control.tick()
        assertEquals(0.75, control.factor(), 1e-9)
    }

    @Test
    fun `recovers additively after 2 s without limiting`() {
        control.onLimited(true)
        control.onLimited(true)
        assertEquals(0.75, control.factor(), 1e-9)

        now = 10_000L
        control.onLimited(false)
        assertEquals(0.75, control.factor(), 1e-9, "clearing starts recovery, it does not jump")

        // Within the 2 s delay nothing changes.
        now = 11_999L
        control.tick()
        assertEquals(0.75, control.factor(), 1e-9)

        // At the 2 s mark the clock starts; one second later +0.05.
        now = 12_000L
        control.tick()
        assertEquals(0.75, control.factor(), 1e-9)

        now = 13_000L
        control.tick()
        assertEquals(0.80, control.factor(), 1e-9)

        // +0.05 per second: 4 s after the 2 s mark the factor is 0.75 + 0.20 = 0.95.
        now = 16_000L
        control.tick()
        assertEquals(0.95, control.factor(), 1e-9)

        // 5 s of recovery brings it back to 1.0, and it stays capped there.
        now = 17_000L
        control.tick()
        assertEquals(1.0, control.factor(), 1e-9)

        now = 40_000L
        control.tick()
        assertEquals(1.0, control.factor(), 1e-9)
    }

    @Test
    fun `repeated small ticks accumulate the same as one big step`() {
        control.onLimited(true)
        control.onLimited(true)
        now = 1_000L
        control.onLimited(false)
        // Ticks every 1 ms from 3000 to 7000 inclusive: the tick at the 2 s mark credits nothing,
        // the rest sum to the full 4 s of recovery.
        var t = 3_000L
        repeat(4_001) {
            now = t
            control.tick()
            t += 1L
        }
        // 4 s of recovery after the 2 s delay: 0.75 + 4 * 0.05 = 0.95.
        assertEquals(0.95, control.factor(), 1e-6)
    }

    @Test
    fun `limited again during recovery restarts the delay and halves from the recovered factor`() {
        control.onLimited(true)
        control.onLimited(true)
        now = 1_000L
        control.onLimited(false)
        now = 5_000L
        control.tick()
        // 0.75 + 0.10 = 0.85 after 2 s of recovery.
        assertEquals(0.85, control.factor(), 1e-9)

        control.onLimited(true)
        assertEquals(0.75, control.factor(), 1e-9, "0.85 halved is 0.425, clamped to the 0.75 floor")

        now = 10_000L
        control.onLimited(false)
        now = 11_999L
        control.tick()
        assertEquals(0.75, control.factor(), 1e-9)
        now = 13_000L
        control.tick()
        assertEquals(0.80, control.factor(), 1e-9)
    }

    @Test
    fun `tracks limited and cleared timestamps`() {
        now = 100L
        control.onLimited(true)
        assertEquals(100L, control.limitedSinceMillis)
        assertEquals(0L, control.clearedAtMillis)

        now = 500L
        control.onLimited(true)
        assertEquals(100L, control.limitedSinceMillis, "stays the time of the transition into limited")

        now = 900L
        control.onLimited(false)
        assertEquals(900L, control.clearedAtMillis)
    }

    @Test
    fun `congestion backs off by 0_7 at most once per 500 ms down to minFactor`() {
        val congested = RelayRateControl({ now }, 0.1)
        now = 10_000L
        congested.onCongested()
        assertEquals(0.7, congested.factor(), 1e-9)
        assertEquals(0L, congested.limitedSinceMillis, "congestion does not set the rate-limited flag")

        now = 10_499L
        congested.onCongested()
        assertEquals(0.7, congested.factor(), 1e-9, "a second call within 500 ms does nothing")

        now = 10_500L
        congested.onCongested()
        assertEquals(0.49, congested.factor(), 1e-9)

        var t = 10_500L
        repeat(10) {
            t += 600L
            now = t
            congested.onCongested()
        }
        assertEquals(0.1, congested.factor(), 1e-9, "repeated calls 600 ms apart reach and stay at minFactor")
        t += 600L
        now = t
        congested.onCongested()
        assertEquals(0.1, congested.factor(), 1e-9)
    }

    @Test
    fun `recovers from congestion after the 2 s delay`() {
        val congested = RelayRateControl({ now }, 0.1)
        now = 1_000L
        congested.onCongested()
        assertEquals(0.7, congested.factor(), 1e-9)

        now = 2_999L
        congested.tick()
        assertEquals(0.7, congested.factor(), 1e-9)
        now = 3_000L
        congested.tick()
        assertEquals(0.7, congested.factor(), 1e-9, "at the 2 s mark nothing is credited yet")
        now = 4_000L
        congested.tick()
        assertEquals(0.75, congested.factor(), 1e-9, "one second of recovery adds 0.05")

        now = 19_000L
        congested.tick()
        assertEquals(1.0, congested.factor(), 1e-9, "recovers up to 1.0")
        now = 29_000L
        congested.tick()
        assertEquals(1.0, congested.factor(), 1e-9, "and stays capped there")
    }
}
