package dev.hopline.client.ui

import dev.hopline.HookRegistration
import dev.hopline.Hopline
import dev.hopline.client.HoplineClient
import dev.hopline.client.InviteFields
import dev.hopline.client.status.StatusColumn
import dev.hopline.client.status.StatusButton
import dev.hopline.client.status.StatusSectionProvider
import dev.hopline.client.status.StatusSections
import dev.hopline.compat.currentScreen
import dev.hopline.compat.openLink
import dev.hopline.compat.show
import dev.hopline.compat.tooltip
import dev.hopline.host.HoplineHost
import dev.hopline.players.HoplinePlayers
import dev.hopline.update.UpdateChecker
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.Tooltip
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component

/**
 * World status screen: the host's invite code, the connection diagnostics and the players, drawn
 * as scrollable sections registered with [StatusSections]. The support mod hosting the world adds
 * its own sections and bottom-row buttons. The invite code is copied automatically once the
 * internet path (P2P) is ready. At the very top, when the update check found a newer release of
 * Hopline or of a mod using its update checker, a notice offers the release notes ("What's new")
 * and "Ignore this version".
 */
internal class HoplineStatusScreen(private val parent: Screen?) : HoplineScreen(Component.translatable("hopline.status.title")) {
    private var autoCopied = false
    private var updateListener: HookRegistration? = null
    private var scrollOffset: Int = 0
    private var toggleShown = false
    private var extraButtonCount = 0
    private var extraRows = 0
    private val extraButtons = ArrayList<Pair<Button, StatusButton>>()

    override fun init() {
        val update = UpdateChecker.available().firstOrNull()
        val shift = if (update != null) NOTICE_SHIFT else 0
        val cx = width / 2
        if (updateListener == null) {
            updateListener = UpdateChecker.addListener {
                if (Minecraft.getInstance().currentScreen === this) rebuildWidgets()
            }
        }
        addRenderableWidget(
            Button.builder(Component.literal("⚙")) { Minecraft.getInstance().show(HoplineSettingsScreen(this)) }
                .bounds(width - 24, 4, 20, 20)
                .tooltip(Tooltip.create(Component.translatable("hopline.settings.title")))
                .build()
        )
        if (update != null) {
            addRenderableWidget(Button.builder(Component.translatable("hopline.update.notes")) { openNotes(update) }
                .bounds(cx - NOTICE_HALF, NOTICE_BUTTON_Y, NOTICE_BUTTON_W, NOTICE_BUTTON_H).build())
            addRenderableWidget(Button.builder(Component.translatable("hopline.update.ignore")) {
                UpdateChecker.dismiss(update.modId, update.release.version)
                rebuildWidgets()
            }.bounds(cx + NOTICE_GAP / 2, NOTICE_BUTTON_Y, NOTICE_BUTTON_W, NOTICE_BUTTON_H).build())
        }
        val hasInvite = BuiltinStatusSections.activeInviteCode() != null || HoplineHost.current() != null
        if (hasInvite) {
            addRenderableWidget(Button.builder(Component.translatable("hopline.invite.copy")) { copyInvite() }
                .bounds(cx - 154, height - 52 + shift, 100, 20).build())
            addRenderableWidget(Button.builder(revealLabel()) { btn ->
                InviteFields.revealInvites = !InviteFields.revealInvites
                btn.message = revealLabel()
            }.bounds(cx - 50, height - 52 + shift, 100, 20).build())
            addRenderableWidget(Button.builder(Component.translatable("gui.done")) { onClose() }
                .bounds(cx + 54, height - 52 + shift, 100, 20).build())
        } else {
            addRenderableWidget(Button.builder(Component.translatable("gui.done")) { onClose() }
                .bounds(cx - 50, height - 52 + shift, 100, 20).build())
        }
        val world = HoplinePlayers.current()
        // Hopline's own toggle: only while its session runs and it started the player services.
        toggleShown = world != null && HoplineHost.current() != null && HoplineClient.ownsPlayers()
        if (toggleShown && world != null) {
            addRenderableWidget(
                Button.builder(offlineLabel(!world.policy.onlineMode)) { btn ->
                    val w = HoplinePlayers.current()
                    val server = Minecraft.getInstance().singleplayerServer
                    if (w != null && server != null) {
                        val next = w.policy.copy(onlineMode = !w.policy.onlineMode)
                        server.execute {
                            HoplinePlayers.updatePolicy(server, next)
                            Minecraft.getInstance().execute { btn.message = offlineLabel(!next.onlineMode) }
                        }
                    }
                }.bounds(cx - 154, height - 76 + shift, 308, 20)
                    .tooltip(Tooltip.create(Component.translatable("hopline.invite.offline.tooltip")))
                    .build()
            )
        }
        extraButtons.clear()
        extraRows = 0
        val extra = StatusSections.visibleSorted().flatMap { it.buttons() }.take(EXTRA_BUTTON_MAX)
        extraButtonCount = extra.size
        if (extra.isNotEmpty()) {
            val widths = extra.map { extraButtonWidth(it) }
            val rowWidth = widths.sum() + (extra.size - 1) * EXTRA_BUTTON_GAP
            val ranges = if (rowWidth <= width - EXTRA_ROW_MARGIN) {
                listOf(0 until extra.size)
            } else {
                val firstCount = (extra.size + 1) / 2
                listOf(0 until firstCount, firstCount until extra.size)
            }
            extraRows = ranges.size
            val bottomRowY = extraRowY(shift)
            for ((r, range) in ranges.withIndex()) {
                val rowY = bottomRowY - (ranges.size - 1 - r) * EXTRA_BUTTON_STEP
                var used = 0
                for (i in range) used += widths[i]
                val total = used + (range.count() - 1) * EXTRA_BUTTON_GAP
                var bx = (width - total) / 2
                for (i in range) {
                    val sb = extra[i]
                    val w = widths[i]
                    val widget = Button.builder(sb.label()) { pressed ->
                        sb.onPress(this)
                        syncExtra(pressed, sb)
                    }.bounds(bx, rowY, w, BUTTON_HEIGHT).build()
                    syncExtra(widget, sb)
                    extraButtons.add(widget to sb)
                    addRenderableWidget(widget)
                    bx += w + EXTRA_BUTTON_GAP
                }
            }
        }
    }

    /**
     * Width of a section button: its label plus [EXTRA_LABEL_PAD] slack, clamped to
     * [EXTRA_BUTTON_MIN_WIDTH]..[EXTRA_BUTTON_MAX_WIDTH]. Measured once in init(); the slack covers
     * a toggle whose label changes text (for example "No" to "Yes").
     */
    private fun extraButtonWidth(sb: StatusButton): Int {
        val labelWidth = try {
            font.width(sb.label())
        } catch (e: Throwable) {
            Hopline.LOG.warn("Hopline hook failed: {}", e.toString())
            0
        }
        return (labelWidth + EXTRA_LABEL_PAD).coerceIn(EXTRA_BUTTON_MIN_WIDTH, EXTRA_BUTTON_MAX_WIDTH)
    }

    /** Re-reads a section button's label and enabled state from its [StatusButton]. */
    private fun syncExtra(button: Button, sb: StatusButton) {
        try {
            button.message = sb.label()
        } catch (e: Throwable) {
            Hopline.LOG.warn("Hopline hook failed: {}", e.toString())
        }
        button.active = try {
            sb.active()
        } catch (e: Throwable) {
            Hopline.LOG.warn("Hopline hook failed: {}", e.toString())
            false
        }
    }

    private fun extraRowY(shift: Int): Int =
        (if (toggleShown) height - 100 else height - 76) + shift

    /** Top of the panel body: 4 px above the highest control row at the bottom of the screen. */
    private fun panelBottom(shift: Int): Int {
        var top = height - 52 + shift
        if (toggleShown) top = minOf(top, height - 76 + shift)
        if (extraButtonCount > 0) top = minOf(top, extraRowY(shift) - (extraRows - 1) * EXTRA_BUTTON_STEP)
        return top - PANEL_GAP
    }

    private fun panelTop(shift: Int): Int = CONTENT_Y + TITLE_GAP + shift

    private fun panelWidth(): Int = minOf(MAX_PANEL_WIDTH, width - PANEL_MARGIN * 2).coerceAtLeast(200)

    private fun openNotes(update: UpdateChecker.Update) {
        try {
            openLink(update.release.url)
        } catch (e: Exception) {
            Hopline.LOG.warn("Hopline: could not open {}: {}", update.release.url, e.message)
        }
    }

    /** Label saying whether non-premium (offline) friends may join ([allowed]). */
    private fun offlineLabel(allowed: Boolean): Component =
        Component.translatable(if (allowed) "hopline.invite.offline.on" else "hopline.invite.offline.off")

    private fun revealLabel(): Component =
        Component.translatable(if (InviteFields.revealInvites) "hopline.serverlist.hide" else "hopline.serverlist.show")

    private fun copyInvite() {
        val code = BuiltinStatusSections.activeInviteCode() ?: return
        BuiltinStatusSections.markInviteShared()
        Minecraft.getInstance().keyboardHandler.clipboard = code
        BuiltinStatusSections.copiedCode = code
    }

    override fun tick() {
        super.tick()
        for ((widget, sb) in extraButtons) syncExtra(widget, sb)
        val s = HoplineHost.current() ?: return
        // Copy once the internet path is settled, so the copied code has every way in.
        if (!autoCopied && s.p2pFinished && s.upnpFinished) {
            autoCopied = true
            copyInvite()
        }
    }

    //? if >=1.20.5 {
    override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean {
        if (maxScroll() <= 0) return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)
    //?} else {
    /*override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollY: Double): Boolean {
        if (maxScroll() <= 0) return super.mouseScrolled(mouseX, mouseY, scrollY)
    *///?}
        if (scrollY == 0.0) return false
        scrollOffset = (scrollOffset - (scrollY * SCROLL_STEP).toInt()).coerceIn(0, maxScroll())
        return true
    }

    //? if >=1.21.9 {
    /*override fun mouseClicked(event: net.minecraft.client.input.MouseButtonEvent, doubleClick: Boolean): Boolean =
        onMouseClick(event.x(), event.y(), event.button()) || super.mouseClicked(event, doubleClick)
    *///?} else {
    override fun mouseClicked(mouseX: Double, mouseY: Double, button: Int): Boolean =
        onMouseClick(mouseX, mouseY, button) || super.mouseClicked(mouseX, mouseY, button)
    //?}

    /** Clicking the ▲ or ▼ scroll arrow scrolls the body by its visible height minus one line. */
    private fun onMouseClick(mouseX: Double, mouseY: Double, button: Int): Boolean {
        if (button != 0) return false
        val max = maxScroll()
        if (max <= 0) return false
        val update = UpdateChecker.available().firstOrNull()
        val shift = if (update != null) NOTICE_SHIFT else 0
        val panelW = panelWidth()
        val panelLeft = width / 2 - panelW / 2
        val bodyTop = panelTop(shift) + PANEL_PAD
        val bodyBottom = panelBottom(shift) - PANEL_PAD
        if (bodyBottom <= bodyTop) return false
        scrollOffset = scrollOffset.coerceIn(0, max)
        val trackX = panelLeft + panelW - PANEL_PAD + 2
        val step = ((bodyBottom - bodyTop) - (font.lineHeight + 3)).coerceAtLeast(0)
        if (step <= 0) return false
        if (scrollOffset > 0 && inArrow(mouseX, mouseY, arrowX(trackX, ARROW_UP), bodyTop, ARROW_UP)) {
            scrollOffset = (scrollOffset - step).coerceIn(0, max)
            return true
        }
        if (scrollOffset < max && inArrow(mouseX, mouseY, arrowX(trackX, ARROW_DOWN), bodyBottom - font.lineHeight, ARROW_DOWN)) {
            scrollOffset = (scrollOffset + step).coerceIn(0, max)
            return true
        }
        return false
    }

    /** True when ([mouseX], [mouseY]) is inside the glyph [arrow]'s box plus [ARROW_PAD] px. */
    private fun inArrow(mouseX: Double, mouseY: Double, x: Int, y: Int, arrow: String): Boolean =
        mouseX >= x - ARROW_PAD && mouseX < x + font.width(arrow) + ARROW_PAD &&
            mouseY >= y - ARROW_PAD && mouseY < y + font.lineHeight + ARROW_PAD

    /** Left x of the scroll [arrow] glyph, at least [ARROW_GAP] px left of the scrollbar track. */
    private fun arrowX(trackX: Int, arrow: String): Int = trackX - ARROW_GAP - font.width(arrow)

    private fun maxScroll(): Int {
        val update = UpdateChecker.available().firstOrNull()
        val shift = if (update != null) NOTICE_SHIFT else 0
        val panelW = panelWidth()
        val x = width / 2 - panelW / 2 + PANEL_PAD
        val innerWidth = (panelW - PANEL_PAD * 2).coerceAtLeast(1)
        val bodyTop = panelTop(shift) + PANEL_PAD
        val bodyBottom = panelBottom(shift) - PANEL_PAD
        val viewHeight = (bodyBottom - bodyTop).coerceAtLeast(0)
        val lineHeight = font.lineHeight + 3
        val providers = StatusSections.visibleSorted()
        val baseHeight = measureSections(providers, x, innerWidth, lineHeight, 0)
        if (baseHeight <= viewHeight) return 0
        val contentHeight = measureSections(providers, x, innerWidth, lineHeight, arrowReserve())
        return (contentHeight - viewHeight).coerceAtLeast(0)
    }

    /** Pixels taken off the column under the arrows while the body scrolls: the arrow glyph plus [ARROW_CLEARANCE]. */
    private fun arrowReserve(): Int = maxOf(font.width(ARROW_UP), font.width(ARROW_DOWN)) + ARROW_CLEARANCE

    /** Lays out the sections without drawing to know how tall the scrollable content is. */
    private fun measureSections(providers: List<StatusSectionProvider>, x: Int, innerWidth: Int, lineHeight: Int, reserve: Int): Int {
        if (providers.isEmpty()) return 0
        if (innerWidth >= TWO_COLUMN_MIN_INNER_WIDTH) {
            val colW = (innerWidth - COLUMN_GAP) / 2
            val left = InfoColumns(font, null, x, colW, 0, lineHeight)
            drawSections(left, providers.filter { it.column == StatusColumn.LEFT })
            val right = InfoColumns(font, null, x + colW + COLUMN_GAP, (colW - reserve).coerceAtLeast(1), 0, lineHeight)
            drawSections(right, providers.filter { it.column == StatusColumn.RIGHT })
            return maxOf(left.y, right.y)
        }
        val single = InfoColumns(font, null, x, (innerWidth - reserve).coerceAtLeast(1), 0, lineHeight)
        drawSections(single, providers)
        return single.y
    }

    private fun drawSections(cols: InfoColumns, providers: List<StatusSectionProvider>) {
        for (provider in providers) {
            cols.sectionHeader(provider.title().string)
            provider.draw(cols)
            cols.y += SECTION_GAP
        }
    }

    override fun render(guiGraphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.render(guiGraphics, mouseX, mouseY, partialTick)
        val cx = width / 2
        val update = UpdateChecker.available().firstOrNull()
        if (update != null) {
            guiGraphics.drawCenteredString(
                font,
                Component.translatable("hopline.update.available", update.displayName, update.release.version, update.installed),
                cx, NOTICE_TEXT_Y, NOTICE,
            )
        }
        val shift = if (update != null) NOTICE_SHIFT else 0
        guiGraphics.drawCenteredString(font, title, cx, CONTENT_Y + shift, TEXT)

        val panelW = panelWidth()
        val panelLeft = width / 2 - panelW / 2
        val x = panelLeft + PANEL_PAD
        val innerWidth = (panelW - PANEL_PAD * 2).coerceAtLeast(1)
        val bodyTop = panelTop(shift) + PANEL_PAD
        val bodyBottom = panelBottom(shift) - PANEL_PAD
        val viewHeight = (bodyBottom - bodyTop).coerceAtLeast(0)
        val lineHeight = font.lineHeight + 3
        val providers = StatusSections.visibleSorted()
        val baseHeight = measureSections(providers, x, innerWidth, lineHeight, 0)
        val scrollable = baseHeight > viewHeight
        val reserve = if (scrollable) arrowReserve() else 0
        val contentHeight = if (scrollable) measureSections(providers, x, innerWidth, lineHeight, reserve) else baseHeight
        val maxScroll = (contentHeight - viewHeight).coerceAtLeast(0)
        scrollOffset = scrollOffset.coerceIn(0, maxScroll)
        val top = bodyTop - scrollOffset

        var clippedHover: String? = null
        guiGraphics.enableScissor(panelLeft + 1, bodyTop, panelLeft + panelW - 1, bodyBottom + 1)
        if (innerWidth >= TWO_COLUMN_MIN_INNER_WIDTH) {
            val colW = (innerWidth - COLUMN_GAP) / 2
            val left = InfoColumns(
                font, guiGraphics, x, colW, top, lineHeight,
                mouseX, mouseY, bodyTop, bodyBottom,
            ) { clippedHover = it }
            drawSections(left, providers.filter { it.column == StatusColumn.LEFT })
            val right = InfoColumns(
                font, guiGraphics, x + colW + COLUMN_GAP, (colW - reserve).coerceAtLeast(1), top, lineHeight,
                mouseX, mouseY, bodyTop, bodyBottom,
            ) { clippedHover = it }
            drawSections(right, providers.filter { it.column == StatusColumn.RIGHT })
        } else {
            val single = InfoColumns(
                font, guiGraphics, x, (innerWidth - reserve).coerceAtLeast(1), top, lineHeight,
                mouseX, mouseY, bodyTop, bodyBottom,
            ) { clippedHover = it }
            drawSections(single, providers)
        }
        guiGraphics.disableScissor()

        if (maxScroll > 0) drawScrollbar(guiGraphics, panelLeft, panelW, bodyTop, bodyBottom, viewHeight, contentHeight, maxScroll)
        val hoverText = clippedHover
        if (hoverText != null) {
            guiGraphics.tooltip(font, Component.literal(hoverText), mouseX, mouseY)
        }
    }

    /** Thin scrollbar in the right padding of the panel while the body is taller than its viewport. */
    private fun drawScrollbar(
        guiGraphics: GuiGraphics,
        panelLeft: Int,
        panelW: Int,
        bodyTop: Int,
        bodyBottom: Int,
        viewHeight: Int,
        contentHeight: Int,
        maxScroll: Int,
    ) {
        val trackX = panelLeft + panelW - PANEL_PAD + 2
        val trackHeight = bodyBottom - bodyTop
        if (trackHeight <= 0 || contentHeight <= 0) return
        guiGraphics.fill(trackX, bodyTop, trackX + SCROLLBAR_WIDTH, bodyBottom, 0x60000000)
        val thumbHeight = maxOf(12, trackHeight * viewHeight / contentHeight).coerceAtMost(trackHeight)
        val thumbY = bodyTop + (trackHeight - thumbHeight) * scrollOffset / maxScroll
        guiGraphics.fill(trackX, thumbY, trackX + SCROLLBAR_WIDTH, thumbY + thumbHeight, 0xFFC0C0C0.toInt())
        if (scrollOffset < maxScroll) {
            guiGraphics.drawString(font, ARROW_DOWN, arrowX(trackX, ARROW_DOWN), bodyBottom - font.lineHeight, HoplineUi.CAPTION, true)
        }
        if (scrollOffset > 0) {
            guiGraphics.drawString(font, ARROW_UP, arrowX(trackX, ARROW_UP), bodyTop, HoplineUi.CAPTION, true)
        }
    }

    override fun removed() {
        updateListener?.close()
        updateListener = null
        super.removed()
    }

    override fun onClose() {
        Minecraft.getInstance().show(parent)
    }

    private companion object {
        // Layout (GUI pixels). The update notice sits at y = 6 with its buttons at y = 17..37, so
        // with the notice the title and everything below it shift down by 10 px (3 px gap below
        // the buttons). The scrollable panel body fills the space between the title and the highest
        // bottom control: the bottom row (Copy / Show-Hide / Done) is at height - 52 + shift, the
        // "Non-premium friends" button at height - 76 + shift, and the row of section buttons either
        // there (without the toggle) or at height - 100 + shift (above it). When the section buttons
        // do not fit on one row they wrap onto a second row above it, pushing the body up by
        // EXTRA_BUTTON_STEP px.
        const val CONTENT_Y = 30
        const val NOTICE_SHIFT = 10
        const val NOTICE_TEXT_Y = 6
        const val NOTICE_BUTTON_Y = 17
        const val NOTICE_BUTTON_W = 100
        const val NOTICE_BUTTON_H = 20
        const val NOTICE_GAP = 8
        const val NOTICE_HALF = NOTICE_BUTTON_W + NOTICE_GAP / 2
        const val NOTICE = 0xFFFFE58C.toInt()

        const val MAX_PANEL_WIDTH = 480
        const val PANEL_MARGIN = 8
        const val PANEL_PAD = 8
        const val PANEL_GAP = 4
        const val TITLE_GAP = 16
        // 427 px scaled (854x480 at scale 2) gives 395 px inner width: two 189 px columns fit the
        // connection section beside the invite and players.
        const val TWO_COLUMN_MIN_INNER_WIDTH = 380
        const val COLUMN_GAP = 16
        const val SECTION_GAP = 6
        const val SCROLL_STEP = 24.0
        const val SCROLLBAR_WIDTH = 3
        const val ARROW_UP = "▲"
        const val ARROW_DOWN = "▼"
        const val ARROW_GAP = 6
        const val ARROW_CLEARANCE = 8
        const val ARROW_PAD = 2
        const val EXTRA_BUTTON_MIN_WIDTH = 80
        const val EXTRA_BUTTON_MAX_WIDTH = 160
        const val EXTRA_LABEL_PAD = 12
        const val EXTRA_ROW_MARGIN = 20
        const val EXTRA_BUTTON_GAP = 4
        const val EXTRA_BUTTON_MAX = 4
        const val BUTTON_HEIGHT = HoplineUi.BUTTON_HEIGHT
        const val EXTRA_BUTTON_STEP = BUTTON_HEIGHT + EXTRA_BUTTON_GAP
    }
}
