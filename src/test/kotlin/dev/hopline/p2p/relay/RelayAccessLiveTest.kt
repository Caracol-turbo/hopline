package dev.hopline.p2p.relay

import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test

/**
 * Live checks of relay access tokens. Enabled only with `HOPLINE_LIVE_RELAY=1`; the relay comes
 * from `HOPLINE_LIVE_RELAY_URL` and its token from `HOPLINE_LIVE_RELAY_TOKEN`. The clients are
 * built directly with that URL, so the tests' `hopline.relays=off` property does not matter.
 */
class RelayAccessLiveTest {
    private val relayUrl: String get() = System.getenv("HOPLINE_LIVE_RELAY_URL").orEmpty().trim()
    private val token: String? get() = System.getenv("HOPLINE_LIVE_RELAY_TOKEN")?.trim()?.ifEmpty { null }

    private fun enabled() {
        assumeTrue(System.getenv("HOPLINE_LIVE_RELAY") == "1", "set HOPLINE_LIVE_RELAY=1 to run the live relay access tests")
        assumeTrue(relayUrl.isNotEmpty(), "set HOPLINE_LIVE_RELAY_URL to the relay to test")
    }

    @Test
    fun `right token connects and forwards a datagram`() {
        enabled()
        val hostId = RelayIdentity.generate()
        val guestId = RelayIdentity.generate()
        val inbox = LinkedBlockingQueue<Pair<ByteArray, ByteArray>>()
        val host = RelayClient(relayUrl, hostId, { source, data -> inbox.offer(source to data) }, authToken = token)
        val guest = RelayClient(relayUrl, guestId, { _, _ -> }, authToken = token)
        try {
            host.start()
            guest.start()
            awaitConnected(20, host, guest)
            val message = "hola".toByteArray()
            assertTrue(guest.send(hostId.endpointId, message), "send was dropped")
            val received = inbox.poll(10, TimeUnit.SECONDS)
            assertNotNull(received, "no datagram received from the relay within 10 s")
            val (source, data) = received ?: return
            assertArrayEquals(guestId.endpointId, source)
            assertArrayEquals(message, data)
        } finally {
            host.close()
            guest.close()
        }
    }

    @Test
    fun `wrong token is denied and does not reconnect`() {
        enabled()
        deniedTest("wrong-token")
    }

    @Test
    fun `no token is denied and does not reconnect`() {
        enabled()
        deniedTest(null)
    }

    private fun deniedTest(useToken: String?) {
        val denied = AtomicInteger()
        val denyReason = AtomicReference<String?>()
        val states = java.util.Collections.synchronizedList(mutableListOf<RelayClient.State>())
        val client = RelayClient(
            relayUrl = relayUrl,
            identity = RelayIdentity.generate(),
            onDatagram = { _, _ -> },
            onStateChange = { states.add(it) },
            authToken = useToken,
            onDenied = { reason ->
                denyReason.set(reason)
                denied.incrementAndGet()
            },
        )
        try {
            client.start()
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
            while ((client.state != RelayClient.State.DENIED || denied.get() < 1) && System.nanoTime() < deadline) {
                Thread.sleep(50)
            }
            assertEquals(RelayClient.State.DENIED, client.state, "client was not denied within 10 s (states=$states)")
            assertTrue(denied.get() >= 1, "onDenied was not called within 10 s")
            // Stay DENIED for longer than the first reconnect backoff (500 ms): no CONNECTING after it.
            Thread.sleep(2_500)
            assertEquals(RelayClient.State.DENIED, client.state, "client reconnected after being denied (states=$states)")
            assertEquals(1, denied.get(), "onDenied should be called once per connection attempt")
            assertEquals("DENIED", states.last().name, "no state change after DENIED (states=$states)")
            assertNotNull(denyReason.get(), "onDenied should receive a reason")
        } finally {
            client.close()
        }
    }

    private fun awaitConnected(seconds: Long, vararg clients: RelayClient) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds)
        while (clients.any { it.state != RelayClient.State.CONNECTED } && System.nanoTime() < deadline) {
            Thread.sleep(50)
        }
        for (client in clients) {
            assertEquals(RelayClient.State.CONNECTED, client.state, "client did not connect to $relayUrl")
        }
    }
}
