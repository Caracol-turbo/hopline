package dev.hopline.client.ui

import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component

/** Base for Hopline's screens: darkens whatever is behind so the text stays readable. */
internal abstract class HoplineScreen(title: Component) : Screen(title) {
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
        const val BACKGROUND_DIM_COLOR: Int = 0x88000000.toInt()
        const val TEXT = 0xFFFFFFFF.toInt()
        const val MUTED = 0xFFA0A0A0.toInt()
        const val GOOD = 0xFF55DD55.toInt()
        const val AMBER = 0xFFFFCC44.toInt()
        const val ERROR = 0xFFFF5555.toInt()
    }
}
