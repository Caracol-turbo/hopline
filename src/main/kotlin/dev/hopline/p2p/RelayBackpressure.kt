package dev.hopline.p2p

/**
 * Hysteresis over the relay bulk queue: [active] turns on once the queued bytes rise above [high]
 * and turns off only when they fall below [low]. While active the stream pump stops feeding game
 * data into KCP, so the TCP reader holds Minecraft back instead of KCP datagrams being dropped.
 */
internal class RelayBackpressure(
    private val high: Long,
    private val low: Long,
) {
    private var queued: Long = 0L

    @Volatile
    var active: Boolean = false
        private set

    @Synchronized
    fun onQueued(bytes: Long) {
        queued += bytes
        if (queued > high) active = true
    }

    @Synchronized
    fun onDrained(bytes: Long) {
        queued = (queued - bytes).coerceAtLeast(0L)
        if (queued < low) active = false
    }
}
