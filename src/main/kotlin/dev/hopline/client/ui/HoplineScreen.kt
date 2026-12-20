package dev.hopline.client.ui

import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component

/**
 * Public base for screens built on Hopline: darkens whatever is behind so the text stays readable
 * on any world. Mods built on Hopline extend it for their own screens; the shared text colours
 * live in the companion object.
 */
abstract class HoplineScreen(title: Component) : Screen(title) {
    //? if >=1.20.5 {
    override fun renderBackground(guiGraphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.renderBackground(guiGraphics, mouseX, mouseY, partialTick)
    //?} else {
    /*override fun renderBackground(guiGraphics: GuiGraphics) {
        super.renderBackground(guiGraphics)
    *///?}
        guiGraphics.fill(0, 0, width, height, BACKGROUND_DIM_COLOR)
    }

    //? if <1.20.5 {
    /*// Before 1.20.5 Screen.render draws no background: draw it under the widgets.
    override fun render(guiGraphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        renderBackground(guiGraphics)
        super.render(guiGraphics, mouseX, mouseY, partialTick)
    }
    *///?}

    companion object {
        /** Overlay drawn over the world behind every [HoplineScreen]. */
        const val BACKGROUND_DIM_COLOR: Int = 0x88000000.toInt()

        /** Normal text: titles, values, status. */
        const val TEXT = 0xFFFFFFFF.toInt()

        /** Secondary text: labels, subtitles, second lines. */
        const val MUTED = 0xFFA0A0A0.toInt()

        /** Healthy or completed state. */
        const val GOOD = 0xFF55DD55.toInt()

        /** In-progress or degraded state. */
        const val AMBER = 0xFFFFCC44.toInt()

        /** Errors and failed states. */
        const val ERROR = 0xFFFF5555.toInt()
    }
}
