package dev.hopline.invite

import dev.hopline.transport.Transport
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HopInviteCodecTest {
    private val room = "123e4567-e89b-12d3-a456-426614174000"
    private val invite = HopInvite(
        name = "My world",
        room = room,
        transports = listOf(Transport("lan", "192.0.2.10:51000"), Transport("p2p", "eyJ2IjoxfQ")),
    )

    @Test
    fun roundTrip() {
        val code = HopInviteCodec.encode(invite)
        assertTrue(code.startsWith("hop1:"))
        assertEquals(invite, HopInviteCodec.decode(code))
        assertEquals(invite, HopInviteCodec.decode("  $code \n"))
    }

    @Test
    fun rejectsOtherPrefixesAndGarbage() {
        assertNull(HopInviteCodec.decode(null))
        assertNull(HopInviteCodec.decode(""))
        assertNull(HopInviteCodec.decode("hop1:"))
        assertNull(HopInviteCodec.decode("hop1:!!!"))
        assertNull(HopInviteCodec.decode("permalan1:" + HopInviteCodec.encode(invite).removePrefix("hop1:")))
        assertNull(HopInviteCodec.decode("example.org:25565"))
    }

    @Test
    fun rejectsBadRoomAndEmptyTransports() {
        assertNull(HopInviteCodec.decode(HopInviteCodec.encode(invite.copy(room = "not-a-uuid"))))
        assertNull(HopInviteCodec.decode(HopInviteCodec.encode(invite.copy(transports = emptyList()))))
    }

    @Test
    fun longNameIsCut() {
        val decoded = HopInviteCodec.decode(HopInviteCodec.encode(invite.copy(name = "x".repeat(200))))
        assertEquals(64, decoded?.name?.length)
    }

    @Test
    fun toStringHidesAddresses() {
        assertTrue("192.0.2.10" !in invite.toString())
    }
}
