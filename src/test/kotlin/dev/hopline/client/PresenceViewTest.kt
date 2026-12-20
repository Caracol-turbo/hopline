package dev.hopline.client

import net.minecraft.ChatFormatting
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class PresenceViewTest {
    @Test
    fun `online shows the round trip, at least 1`() {
        assertEquals(
            PresenceView("hopline.serverlist.motd.online", ChatFormatting.GRAY, 42, true),
            presenceView(PresenceResult.Online(42)),
        )
        assertEquals(1, presenceView(PresenceResult.Online(0)).ping)
    }

    @Test
    fun `offline is unreachable`() {
        assertEquals(
            PresenceView("hopline.serverlist.motd.offline", ChatFormatting.DARK_GRAY, -1, false),
            presenceView(PresenceResult.Offline),
        )
    }

    @Test
    fun `unknown keeps the old text`() {
        assertEquals(
            PresenceView("hopline.serverlist.motd", ChatFormatting.GRAY, 0, true),
            presenceView(PresenceResult.Unknown),
        )
    }
}
