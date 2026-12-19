package dev.hopline

import org.slf4j.Logger
import org.slf4j.LoggerFactory
import java.util.function.Supplier

/** Hopline: play a singleplayer world with friends, no accounts and no cloud. */
object Hopline {
    const val MOD_ID = "hopline"

    @JvmField
    val LOG: Logger = LoggerFactory.getLogger("Hopline")

    /** "modid@version" of every loaded mod; set by the loader entrypoint. */
    @JvmStatic
    var modListProvider: () -> List<String> = { emptyList() }

    @JvmStatic
    fun setModList(supplier: Supplier<List<String>>) {
        modListProvider = { supplier.get() }
    }

    @JvmStatic
    fun init(platform: String) {
        LOG.info("Hopline init on {}", platform)
    }
}
