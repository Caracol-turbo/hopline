package dev.hopline.join

/**
 * Whether a session runs over a slow relay, the trigger for add-on routes' advice
 * ([dev.hopline.api.transport.HoplineTransport.slowRelayAdvice]). Pure, unit-tested.
 */
internal object SlowRelay {
    /** The relay pacer has been throttled this long: the relay is saturating. */
    const val THROTTLED_SLOW_MS = 10_000L

    /** Round trip above which an own relay counts as slow (the caller passes the lower of two samples). */
    const val SLOW_RTT_MS = 400

    enum class Route { DIRECT, OWN_RELAY, PUBLIC_RELAY }

    data class Input(
        val route: Route,
        /** The relay reports rate limiting right now. */
        val rateLimited: Boolean = false,
        /** How long the relay pacer has been below full rate (0 when not throttled). */
        val throttledForMs: Long = 0L,
        /** Round trip, or null when unknown. */
        val rttMs: Int? = null,
    )

    fun isSlow(input: Input): Boolean = when (input.route) {
        Route.DIRECT -> false
        Route.PUBLIC_RELAY -> true
        Route.OWN_RELAY -> input.rateLimited ||
            input.throttledForMs > THROTTLED_SLOW_MS ||
            (input.rttMs != null && input.rttMs > SLOW_RTT_MS)
    }

    fun describe(input: Input): String =
        "route=${input.route.name.lowercase()}, rateLimited=${input.rateLimited}, " +
            "throttled=${input.throttledForMs / 1000} s, rtt=${input.rttMs ?: "?"} ms"
}
