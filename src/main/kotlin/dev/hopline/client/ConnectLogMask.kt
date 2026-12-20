package dev.hopline.client

import dev.hopline.Hopline
import dev.hopline.util.LogSafe
import org.apache.logging.log4j.LogManager
import org.apache.logging.log4j.core.Filter
import org.apache.logging.log4j.core.LogEvent
import org.apache.logging.log4j.core.LoggerContext
import org.apache.logging.log4j.core.filter.AbstractFilter

/**
 * B11: vanilla's connect thread logs "Connecting to <host>, <port>". For a Hopline or PermaLAN join
 * over a direct route that host is the friend's real IP, and logs get shared. Around those joins
 * that one line is dropped and Hopline logs a masked one instead; other servers are untouched.
 */
object ConnectLogMask {
    private const val VANILLA_FORMAT = "Connecting to {}, {}"
    private const val WINDOW_MS = 30_000L

    @Volatile
    private var armedUntil = 0L

    @Volatile
    private var installed = false

    /** Adds the filter to the logging configuration once (client start). */
    @JvmStatic
    fun install() {
        if (installed) return
        installed = true
        try {
            val ctx = LogManager.getContext(false) as? LoggerContext ?: return
            ctx.configuration.addFilter(VanillaLineFilter)
            ctx.updateLoggers()
        } catch (e: Throwable) {
            Hopline.LOG.debug("Hopline: could not install the connect log filter: {}", e.toString())
        }
    }

    /** Called right before a Hopline/PermaLAN join connects: logs the masked line, hides vanilla's. */
    @JvmStatic
    fun arm(host: String, port: Int) {
        armedUntil = System.currentTimeMillis() + WINDOW_MS
        Hopline.LOG.info("Connecting to the shared world at {}", masked(host, port))
    }

    /** The address as Hopline logs it: loopback stays readable (tunnel), anything else is masked. */
    @JvmStatic
    fun masked(host: String, port: Int): String = LogSafe.addr(host, port)

    /** True when [format] is vanilla's connect line and a Hopline join is in progress (consumes it). */
    internal fun shouldDrop(format: String?, now: Long = System.currentTimeMillis()): Boolean {
        if (format != VANILLA_FORMAT) return false
        if (now > armedUntil) return false
        armedUntil = 0L
        return true
    }

    private object VanillaLineFilter : AbstractFilter(Filter.Result.NEUTRAL, Filter.Result.NEUTRAL) {
        override fun filter(event: LogEvent): Filter.Result =
            if (shouldDrop(event.message?.format)) Filter.Result.DENY else Filter.Result.NEUTRAL
    }
}
