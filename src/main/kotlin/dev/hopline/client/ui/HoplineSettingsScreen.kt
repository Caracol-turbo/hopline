package dev.hopline.client.ui

import dev.hopline.client.HoplineClient
import dev.hopline.client.settings.SettingsPage
import dev.hopline.client.settings.SettingsPages
import dev.hopline.compat.show
import dev.hopline.players.HoplinePlayers
import dev.hopline.players.JoinPolicy
import dev.hopline.update.UpdateChecker
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.Tooltip
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component

/**
 * Hopline's settings screen: the update check, the settings of the world Hopline hosts and one
 * button per page registered with [SettingsPages].
 */
internal class HoplineSettingsScreen(private val parent: Screen?) :
    HoplineScreen(Component.translatable("hopline.settings.title")) {
    private val headings = ArrayList<Heading>()

    private class Row(val headingKey: String?, val button: ((Int, Int) -> Button)? = null)

    private class Heading(val label: Component, val y: Int)

    override fun init() {
        val rows = ArrayList<Row>()
        rows.add(Row("hopline.settings.general"))
        rows.add(Row(null) { x, y -> updateToggle(x, y) })
        val world = HoplinePlayers.current()
        val server = Minecraft.getInstance().singleplayerServer
        if (world != null && HoplineClient.ownsPlayers() && server != null) {
            val policy = world.policy
            rows.add(Row("hopline.settings.world"))
            rows.add(Row(null) { x, y ->
                policyToggle(
                    x, y,
                    onKey = "hopline.invite.offline.on",
                    offKey = "hopline.invite.offline.off",
                    tooltipKey = "hopline.invite.offline.tooltip",
                    initial = !policy.onlineMode,
                    read = { !it.onlineMode },
                    change = { it.copy(onlineMode = !it.onlineMode) },
                )
            })
            rows.add(Row(null) { x, y ->
                policyToggle(
                    x, y,
                    onKey = "hopline.settings.skins.on",
                    offKey = "hopline.settings.skins.off",
                    tooltipKey = "hopline.settings.skins.tooltip",
                    initial = policy.skins.skinsEnabled,
                    read = { it.skins.skinsEnabled },
                    change = { it.copy(skins = it.skins.copy(skinsEnabled = !it.skins.skinsEnabled)) },
                )
            })
            rows.add(Row(null) { x, y ->
                policyToggle(
                    x, y,
                    onKey = "hopline.settings.auto_skins.on",
                    offKey = "hopline.settings.auto_skins.off",
                    tooltipKey = "hopline.settings.auto_skins.tooltip",
                    initial = policy.skins.autoSkins,
                    read = { it.skins.autoSkins },
                    change = { it.copy(skins = it.skins.copy(autoSkins = !it.skins.autoSkins)) },
                )
            })
            rows.add(Row(null) { x, y ->
                policyToggle(
                    x, y,
                    onKey = "hopline.settings.skin_commands.on",
                    offKey = "hopline.settings.skin_commands.off",
                    tooltipKey = "hopline.settings.skin_commands.tooltip",
                    initial = policy.skins.customSkinCommands,
                    read = { it.skins.customSkinCommands },
                    change = { it.copy(skins = it.skins.copy(customSkinCommands = !it.skins.customSkinCommands)) },
                )
            })
        }
        val pages = SettingsPages.sorted()
        if (pages.isNotEmpty()) {
            rows.add(Row("hopline.settings.pages"))
            for (page in pages) rows.add(Row(null) { x, y -> pageButton(x, y, page) })
        }
        layout(rows)
        addRenderableWidget(
            Button.builder(Component.translatable("gui.done")) { onClose() }
                .bounds(width / 2 - DONE_WIDTH / 2, height - DONE_Y_OFFSET, DONE_WIDTH, BUTTON_HEIGHT).build(),
        )
    }

    /** Lays out the heading and button rows in one centred column, shrinking the gap when they do not fit. */
    private fun layout(rows: List<Row>) {
        val headingHeight = font.lineHeight + 2
        fun rowHeight(row: Row): Int = if (row.headingKey != null) headingHeight else BUTTON_HEIGHT
        fun total(gap: Int): Int = rows.sumOf { rowHeight(it) } + gap * (rows.size - 1).coerceAtLeast(0)
        val top = TITLE_Y + font.lineHeight + CONTENT_GAP
        val bottom = height - DONE_Y_OFFSET - DONE_GAP
        val available = (bottom - top).coerceAtLeast(0)
        val gap = if (total(BUTTON_GAP) <= available) BUTTON_GAP else SMALL_GAP
        var y = top + ((available - total(gap)).coerceAtLeast(0) / 2)
        val x = width / 2 - BUTTON_WIDTH / 2
        headings.clear()
        for ((i, row) in rows.withIndex()) {
            if (i > 0) y += gap
            val key = row.headingKey
            if (key != null) {
                headings.add(Heading(Component.translatable(key), y))
            } else {
                row.button?.let { addRenderableWidget(it.invoke(x, y)) }
            }
            y += rowHeight(row)
        }
    }

    private fun updateToggle(x: Int, y: Int): Button {
        val forced = System.getProperty(UpdateChecker.ENABLED_PROPERTY) == "false"
        fun label(enabled: Boolean): Component =
            Component.translatable(if (enabled) "hopline.settings.update_check.on" else "hopline.settings.update_check.off")
        val button = Button.builder(label(UpdateChecker.isEnabled())) { pressed ->
            UpdateChecker.setEnabled(!UpdateChecker.isEnabled())
            pressed.message = label(UpdateChecker.isEnabled())
        }.bounds(x, y, BUTTON_WIDTH, BUTTON_HEIGHT)
            .tooltip(Tooltip.create(Component.translatable(
                if (forced) "hopline.settings.update_check.forced" else "hopline.settings.update_check.tooltip",
            )))
            .build()
        if (forced) button.active = false
        return button
    }

    /** A toggle over the active world's policy: reads the cached policy and writes on the server thread. */
    private fun policyToggle(
        x: Int,
        y: Int,
        onKey: String,
        offKey: String,
        tooltipKey: String,
        initial: Boolean,
        read: (JoinPolicy) -> Boolean,
        change: (JoinPolicy) -> JoinPolicy,
    ): Button {
        fun label(on: Boolean): Component = Component.translatable(if (on) onKey else offKey)
        return Button.builder(label(initial)) { pressed ->
            val world = HoplinePlayers.current()
            val server = Minecraft.getInstance().singleplayerServer
            if (world != null && server != null) {
                server.execute {
                    val next = change(world.policy)
                    HoplinePlayers.updatePolicy(server, next)
                    Minecraft.getInstance().execute { pressed.message = label(read(next)) }
                }
            }
        }.bounds(x, y, BUTTON_WIDTH, BUTTON_HEIGHT)
            .tooltip(Tooltip.create(Component.translatable(tooltipKey)))
            .build()
    }

    private fun pageButton(x: Int, y: Int, page: SettingsPage): Button {
        val builder = Button.builder(page.title()) {
            Minecraft.getInstance().show(page.open(this))
        }.bounds(x, y, BUTTON_WIDTH, BUTTON_HEIGHT)
        page.description()?.let { builder.tooltip(Tooltip.create(it)) }
        return builder.build()
    }

    override fun render(guiGraphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.render(guiGraphics, mouseX, mouseY, partialTick)
        val cx = width / 2
        guiGraphics.drawCenteredString(font, title, cx, TITLE_Y, TEXT)
        for (heading in headings) {
            guiGraphics.drawString(font, heading.label, cx - BUTTON_WIDTH / 2, heading.y, HEADING_COLOR, false)
        }
    }

    override fun onClose() {
        Minecraft.getInstance().show(parent)
    }

    private companion object {
        const val TITLE_Y = 16
        const val CONTENT_GAP = 10
        const val DONE_Y_OFFSET = 28
        const val DONE_GAP = 8
        const val BUTTON_WIDTH = 200
        const val DONE_WIDTH = 200
        const val BUTTON_HEIGHT = HoplineUi.BUTTON_HEIGHT
        const val BUTTON_GAP = 4
        const val SMALL_GAP = 2
        const val HEADING_COLOR = 0xFFFFD966.toInt()
    }
}
