package dev.hopline.client.ui

/**
 * Colours (0xFFRRGGBB ARGB ints) and layout sizes for screens built on [HoplineScreen], beyond
 * the shared text colours kept on [HoplineScreen] itself ([HoplineScreen.TEXT],
 * [HoplineScreen.MUTED], [HoplineScreen.GOOD], [HoplineScreen.AMBER], [HoplineScreen.ERROR]).
 */
object HoplineUi {
    /** Inactive or pending items, image borders. */
    const val GRAY = 0xFF808080.toInt()

    /** Image captions. */
    const val CAPTION = 0xFFC0C0C0.toInt()

    /** Warnings and notes. */
    const val WARN = 0xFFFFFF55.toInt()

    /** Success messages. */
    const val SUCCESS = 0xFF55FF55.toInt()

    /** Approaching expiry or retention warnings. */
    const val ORANGE = 0xFFFFAA00.toInt()

    /** Blocking problems in mod mismatch screens. */
    const val BLOCK = 0xFFFF8080.toInt()

    /** Border of the dark content panels. */
    const val PANEL_BORDER = 0xFF4A4A4A.toInt()

    /** Height of a standard button. */
    const val BUTTON_HEIGHT = 20
}
