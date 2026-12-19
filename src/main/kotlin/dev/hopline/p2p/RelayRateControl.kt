package dev.hopline.p2p

/**
 * Rate factor for the relay pacer: 1.0 normally. Each time the relay reports rate limiting the factor
 * is halved, down to [minFactor]; [onCongested] backs off by [RELAY_CONGESTION_BACKOFF] when the
 * relay client's queue is backed up. Once the relay clears, [tick] recovers it additively:
 * after [RELAY_RATE_RECOVERY_DELAY_MS] without limiting, +[RELAY_RATE_RECOVERY_PER_SEC] per second
 * back up to 1.0. The 0.75 floor of n0's relays keeps the pacer at 75 KB/s: the base 100 KB/s is
 * already below the relay's ~128 KB/s trigger, and the relay slows (never drops) above it, so deeper
 * cuts only starve the ordered stream.
 */
internal class RelayRateControl(
    private val nowMillis: () -> Long,
    private val minFactor: Double = RELAY_RATE_MIN_FACTOR,
) {
    @Volatile
    private var factor = 1.0

    @Volatile
    private var limited = false

    /** When the relay reported rate limiting (last transition into limited), or 0. */
    @Volatile
    var limitedSinceMillis = 0L
        private set

    /** When the relay stopped reporting rate limiting (last transition out), or 0. */
    @Volatile
    var clearedAtMillis = 0L
        private set

    /** Last time [tick] credited recovery. */
    private var recoveryAccountedAtMillis = 0L

    /** Last time [onCongested] backed off; starts one back-off interval in the past so the first call always applies. */
    private var lastCongestedAtMillis = -RELAY_CONGESTION_MIN_INTERVAL_MS

    fun factor(): Double = factor

    @Synchronized
    fun onLimited(limited: Boolean) {
        val now = nowMillis()
        if (limited) {
            if (!this.limited) {
                this.limited = true
                limitedSinceMillis = now
                clearedAtMillis = 0L
            }
            factor = maxOf(minFactor, factor * RELAY_RATE_BACKOFF)
        } else if (this.limited || factor < 1.0) {
            this.limited = false
            clearedAtMillis = now
            recoveryAccountedAtMillis = now
        }
    }

    /**
     * The relay client's send queue is backed up: back off by [RELAY_CONGESTION_BACKOFF], at most
     * once per [RELAY_CONGESTION_MIN_INTERVAL_MS]. Does not set the rate-limited flag; [tick]
     * recovers from this like from clearing a limit.
     */
    @Synchronized
    fun onCongested() {
        val now = nowMillis()
        if (now - lastCongestedAtMillis < RELAY_CONGESTION_MIN_INTERVAL_MS) return
        lastCongestedAtMillis = now
        factor = maxOf(minFactor, factor * RELAY_CONGESTION_BACKOFF)
        clearedAtMillis = now
        recoveryAccountedAtMillis = now
    }

    /** Advances recovery; call on every relay flush. */
    @Synchronized
    fun tick() {
        if (limited || factor >= 1.0) return
        val now = nowMillis()
        val recoveryStart = clearedAtMillis + RELAY_RATE_RECOVERY_DELAY_MS
        if (now < recoveryStart) return
        val from = maxOf(recoveryAccountedAtMillis, recoveryStart)
        val elapsed = now - from
        if (elapsed <= 0L) return
        factor = minOf(1.0, factor + elapsed * RELAY_RATE_RECOVERY_PER_SEC / 1000.0)
        recoveryAccountedAtMillis = now
    }

    companion object {
        const val RELAY_RATE_MIN_FACTOR = 0.75
        const val RELAY_RATE_BACKOFF = 0.5
        const val RELAY_CONGESTION_BACKOFF = 0.7
        const val RELAY_CONGESTION_MIN_INTERVAL_MS = 500L
        const val RELAY_RATE_RECOVERY_DELAY_MS = 2_000L
        const val RELAY_RATE_RECOVERY_PER_SEC = 0.05
    }
}
