package dev.hopline.client.ui

import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.network.chat.Component

/**
 * Draws one column of status rows: section headers, "label: value" items and plain lines. Every
 * line is clipped with an ellipsis to the column width; hovering an item whose value was clipped,
 * or an item with an explicit [hover] text, reports that full text through [onClippedHover].
 *
 * A column built with a null [gg] only measures: nothing is drawn, and [y] advances exactly as
 * when drawing, so callers can size a scrollable area before rendering it.
 *
 * @param font font used to measure and draw the text
 * @param gg graphics to draw on, or null for a measuring pass
 * @param x left edge of the column in GUI pixels
 * @param width width of the column in GUI pixels; section headers and plain lines are clipped to it
 * @param y top of the next row in GUI pixels, advanced by every draw call
 * @param lineHeight vertical advance of an item or plain line in GUI pixels
 * @param mouseX mouse x in GUI pixels for hover detection, or -1 to disable it
 * @param mouseY mouse y in GUI pixels for hover detection, or -1 to disable it
 * @param visibleTop first y of the visible area; rows starting above it are never hovered
 * @param visibleBottom first y below the visible area; rows starting at or below it are never hovered
 * @param onClippedHover called with the full text to show for the hovered item
 */
class InfoColumns(
    private val font: Font,
    private val gg: GuiGraphics?,
    private val x: Int,
    private val width: Int,
    var y: Int,
    private val lineHeight: Int,
    private val mouseX: Int = -1,
    private val mouseY: Int = -1,
    private val visibleTop: Int = Int.MIN_VALUE,
    private val visibleBottom: Int = Int.MAX_VALUE,
    private val onClippedHover: (String) -> Unit = {},
) {
    private val itemX: Int get() = x + ITEM_INDENT
    private val itemWidth: Int get() = (width - ITEM_INDENT).coerceAtLeast(1)

    private fun isRowHovered(): Boolean =
        mouseX >= itemX && mouseX < itemX + itemWidth &&
            mouseY >= y && mouseY < y + lineHeight &&
            y >= visibleTop && y < visibleBottom

    /** Draws the section header [text] in the header colour and advances [y] by the font height plus 2 px. */
    fun sectionHeader(text: String) {
        val g = gg
        if (g != null) {
            g.drawString(font, clipText(text, width), x, y, HEADER_COLOR, false)
        }
        y += font.lineHeight + 2
    }

    /** Draws the section header [text] (for example a translated `Component`) like [sectionHeader]. */
    fun sectionHeader(text: Component) {
        sectionHeader(text.string)
    }

    /**
     * Draws the translation key [labelKey] followed by ": " as the label, then [value] in
     * [valueColor], both clipped to the column. [hover], or the full [value] when it was clipped,
     * is reported to [onClippedHover] while the row is hovered. Advances [y] by [lineHeight].
     */
    fun item(labelKey: String, value: String, valueColor: Int = VALUE_COLOR, hover: String? = null) {
        drawItem(Component.translatable(labelKey), value, valueColor, hover)
    }

    /**
     * Draws the already built [label] followed by ": " as the label, then [value] in
     * [valueColor], both clipped to the column. [hover], or the full [value] when it was clipped,
     * is reported to [onClippedHover] while the row is hovered. Advances [y] by [lineHeight].
     */
    fun item(label: Component, value: String, valueColor: Int = VALUE_COLOR, hover: String? = null) {
        drawItem(label, value, valueColor, hover)
    }

    /** Draws the plain line [text] in [color], clipped to the column, and advances [y] by [lineHeight]. */
    fun plainLine(text: String, color: Int) {
        val g = gg
        if (g != null) {
            g.drawString(font, clipText(text, itemWidth), itemX, y, color, false)
        }
        y += lineHeight
    }

    /** Draws [text] in [color] word-wrapped to the column without clipping, advancing [y] by [lineHeight] per line. */
    fun wrappedLine(text: String, color: Int) {
        val g = gg
        for (line in font.wrapLines(Component.literal(text), itemWidth)) {
            if (g != null) {
                g.drawString(font, line, itemX, y, color, false)
            }
            y += lineHeight
        }
    }

    private fun drawItem(label: Component, value: String, valueColor: Int, hover: String?) {
        val g = gg
        if (g != null) {
            val shown = label.copy().append(": ")
            val labelW = font.width(shown)
            g.drawString(font, clipText(shown.string, itemWidth), itemX, y, LABEL_COLOR, false)
            val clipped = clipText(value, (itemWidth - labelW).coerceAtLeast(0))
            g.drawString(font, clipped, itemX + labelW, y, valueColor, false)
            if ((clipped != value || hover != null) && isRowHovered()) {
                onClippedHover(hover ?: value)
            }
        }
        y += lineHeight
    }

    private fun clipText(text: String, maxWidth: Int): String = font.ellipsize(text, maxWidth)

    private companion object {
        const val ITEM_INDENT = 8
        const val HEADER_COLOR = 0xFFFFD966.toInt()
        const val LABEL_COLOR = HoplineScreen.MUTED
        const val VALUE_COLOR = HoplineScreen.TEXT
    }
}
