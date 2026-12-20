package dev.hopline.client.ui

import net.minecraft.client.gui.GuiGraphics
import net.minecraft.network.chat.Component

/**
 * A vanilla yes/no question with the same darkened background as [HoplineScreen], for screens
 * built on Hopline that confirm an action. [callback] receives true for yes and false for no.
 */
class HoplineConfirmScreen(
    callback: it.unimi.dsi.fastutil.booleans.BooleanConsumer,
    title: Component,
    message: Component,
    yes: Component,
    no: Component,
) : net.minecraft.client.gui.screens.ConfirmScreen(callback, title, message, yes, no) {
    //? if >=1.20.5 {
    override fun renderBackground(guiGraphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.renderBackground(guiGraphics, mouseX, mouseY, partialTick)
    //?} else {
    /*override fun renderBackground(guiGraphics: GuiGraphics) {
        super.renderBackground(guiGraphics)
    *///?}
        guiGraphics.fill(0, 0, width, height, HoplineScreen.BACKGROUND_DIM_COLOR)
    }
    // No render() override before 1.20.5: ConfirmScreen.render already draws the background there.
}
