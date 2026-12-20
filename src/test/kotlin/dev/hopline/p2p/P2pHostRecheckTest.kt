package dev.hopline.p2p

import dev.hopline.p2p.relay.RelayMap
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class P2pHostRecheckTest {
    private val n0 = RelayMap.BUILTIN_RELAYS.first().url
    private val own = RelayMap.BUILTIN_RELAYS.last().url

    @Test
    fun `re-checks when the first pick was FASTEST and an own relay is available`() {
        val pick = RelayMap.RelayPick(n0, 108L, RelayMap.PickReason.FASTEST)
        assertTrue(shouldRecheck(pick, listOf(n0, own), hasRelaySessions = false))
    }

    @Test
    fun `re-checks when no relay replied at start and an own relay is available`() {
        val pick = RelayMap.RelayPick(n0, null, RelayMap.PickReason.NO_REPLY)
        assertTrue(shouldRecheck(pick, listOf(n0, own), hasRelaySessions = false))
        assertTrue(shouldRecheck(pick, listOf(own, n0), hasRelaySessions = false))
    }

    @Test
    fun `does not re-check when our relay was already PREFERRED or there was no pick`() {
        assertFalse(shouldRecheck(RelayMap.RelayPick(own, 118L, RelayMap.PickReason.PREFERRED), listOf(n0, own), false))
        assertFalse(shouldRecheck(null, listOf(n0, own), false))
    }

    @Test
    fun `does not re-check when no configured relay is our own`() {
        val fastest = RelayMap.RelayPick(n0, 108L, RelayMap.PickReason.FASTEST)
        val noReply = RelayMap.RelayPick(n0, null, RelayMap.PickReason.NO_REPLY)
        assertFalse(shouldRecheck(fastest, listOf(n0), false))
        assertFalse(shouldRecheck(fastest, emptyList(), false))
        assertFalse(shouldRecheck(noReply, listOf(n0), false))
        assertFalse(shouldRecheck(noReply, emptyList(), false))
    }

    @Test
    fun `does not re-check while a guest uses the relay path`() {
        val fastest = RelayMap.RelayPick(n0, 108L, RelayMap.PickReason.FASTEST)
        val noReply = RelayMap.RelayPick(n0, null, RelayMap.PickReason.NO_REPLY)
        assertFalse(shouldRecheck(fastest, listOf(n0, own), hasRelaySessions = true))
        assertFalse(shouldRecheck(noReply, listOf(n0, own), hasRelaySessions = true))
    }
}
