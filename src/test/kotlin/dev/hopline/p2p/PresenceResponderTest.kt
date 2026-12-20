package dev.hopline.p2p

import org.junit.jupiter.api.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PresenceResponderTest {
    private var clock = 1_000_000L
    private fun src(n: Int) = ByteArray(32) { n.toByte() }

    @Test
    fun `three per source per ten seconds then recovers`() {
        val r = PresenceResponder { clock }
        repeat(3) { assertTrue(r.allow(src(1))) }
        assertFalse(r.allow(src(1)))
        assertTrue(r.allow(src(2)))
        clock += 10_000
        assertTrue(r.allow(src(1)))
    }

    @Test
    fun `thirty replies per minute overall`() {
        val r = PresenceResponder { clock }
        for (i in 0 until 30) {
            assertTrue(r.allow(src(i)), "reply $i")
            clock += 100
        }
        assertFalse(r.allow(src(100)))
        clock += 60_000
        assertTrue(r.allow(src(100)))
    }

    @Test
    fun `many sources stay bounded and keep working`() {
        val r = PresenceResponder { clock }
        for (i in 0 until 1000) {
            assertTrue(r.allow(byteArrayOf((i shr 8).toByte(), i.toByte())))
            clock += 3_000
        }
    }
}
