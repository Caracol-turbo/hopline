package dev.hopline

import org.slf4j.Logger
import org.slf4j.LoggerFactory

/** Hopline: play a singleplayer world with friends, no accounts and no cloud. */
object Hopline {
    const val MOD_ID = "hopline"

    @JvmField
    val LOG: Logger = LoggerFactory.getLogger("Hopline")

    @JvmStatic
    fun init(platform: String) {
        LOG.info("Hopline init on {}", platform)
    }
}
