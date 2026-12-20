package dev.hopline.join

import dev.hopline.join.SlowRelay.Input
import dev.hopline.join.SlowRelay.Route
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SlowRelayTest {
    @Test
    fun directIsNeverSlow() {
        assertFalse(SlowRelay.isSlow(Input(Route.DIRECT, rateLimited = true, throttledForMs = 60_000, rttMs = 900)))
    }

    @Test
    fun publicRelayIsAlwaysSlow() {
        assertTrue(SlowRelay.isSlow(Input(Route.PUBLIC_RELAY, rttMs = 20)))
    }

    @Test
    fun healthyOwnRelayIsNotSlow() {
        assertFalse(SlowRelay.isSlow(Input(Route.OWN_RELAY, rttMs = 60)))
        assertFalse(SlowRelay.isSlow(Input(Route.OWN_RELAY, throttledForMs = SlowRelay.THROTTLED_SLOW_MS, rttMs = SlowRelay.SLOW_RTT_MS)))
        assertFalse(SlowRelay.isSlow(Input(Route.OWN_RELAY, rttMs = null)))
    }

    @Test
    fun ownRelayTurnsSlowOnLimitThrottleOrRtt() {
        assertTrue(SlowRelay.isSlow(Input(Route.OWN_RELAY, rateLimited = true)))
        assertTrue(SlowRelay.isSlow(Input(Route.OWN_RELAY, throttledForMs = SlowRelay.THROTTLED_SLOW_MS + 1)))
        assertTrue(SlowRelay.isSlow(Input(Route.OWN_RELAY, rttMs = SlowRelay.SLOW_RTT_MS + 1)))
    }
}
