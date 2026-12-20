package dev.hopline.p2p

import org.junit.jupiter.api.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class PresenceTest {
    private val nonce = ByteArray(16) { (it + 1).toByte() }

    @Test
    fun `ping and ack round trip`() {
        assertContentEquals(nonce, Presence.decodePing(Presence.encodePing(nonce)))
        assertContentEquals(nonce, Presence.decodeAck(Presence.encodeAck(nonce)))
    }

    @Test
    fun `a ping is not an ack`() {
        assertNull(Presence.decodeAck(Presence.encodePing(nonce)))
    }

    @Test
    fun `garbage empty and wrong json give null`() {
        val inputs = listOf(
            "", "garbage", "[]", "null", "{}", "{\"v\":1}", "{\"v\":2,\"n\":\"AQID\"}",
            "{\"v\":1,\"n\":5}", "{\"v\":1,\"n\":\"!!!\"}", "{\"v\":1,\"n\":\"\"}",
        )
        for (text in inputs) {
            assertNull(Presence.decodePing(text.toByteArray()), text)
            assertNull(Presence.decodeAck(text.toByteArray()), text)
        }
        assertNull(Presence.decodePing(ByteArray(0)))
        assertNull(Presence.decodePing(ByteArray(40) { 0xff.toByte() }))
    }

    @Test
    fun `sealed with one key cannot be opened with another`() {
        val a = NtfySignal.key("room", "pubA")
        val b = NtfySignal.key("room", "pubB")
        val sealed = NtfySignal.seal(a, Presence.encodePing(nonce))
        assertNull(NtfySignal.open(b, sealed))
        assertNotNull(NtfySignal.open(a, sealed))
    }
}
