package dev.hopline.api.transport

import dev.hopline.invite.HopInvite
import dev.hopline.invite.HopInviteCodec
import dev.hopline.join.TransportConnector
import dev.hopline.transport.Transport
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame

internal class FakeProvider(override val type: String) : HoplineTransport {
    override val displayName: String = "Fake"

    override fun status(): TransportStatus = TransportStatus(TransportStatus.State.READY)

    override fun startHosting(port: Int): HostedRoute? = null

    override fun connect(addr: String, timeoutMs: Long, isCancelled: () -> Boolean): RouteTunnel? = null
}

class HoplineTransportsTest {
    private val room = "123e4567-e89b-12d3-a456-426614174000"

    @Test
    fun registerMakesProviderVisibleUntilClosed() {
        val provider = FakeProvider("fake-test-visible")
        val registration = HoplineTransports.register(provider)
        try {
            assertSame(provider, HoplineTransports.forType("fake-test-visible"))
            assertEquals(listOf(provider), HoplineTransports.all().filter { it.type == "fake-test-visible" })
        } finally {
            registration.close()
        }
        assertNull(HoplineTransports.forType("fake-test-visible"))
        assertEquals(0, HoplineTransports.all().count { it.type == "fake-test-visible" })
    }

    @Test
    fun registerRejectsMalformedAndBuiltInTypes() {
        val before = HoplineTransports.all().size
        val invalidTypes = listOf("", "Example", "a b", "a".repeat(33)) +
            listOf("lan", "tailscale", "upnp", "p2p", "e4mc")
        for (type in invalidTypes) {
            assertFailsWith<IllegalArgumentException>("type '$type' should be rejected") {
                HoplineTransports.register(FakeProvider(type))
            }
        }
        assertEquals(before, HoplineTransports.all().size)
        assertEquals(setOf("lan", "tailscale", "upnp", "p2p", "e4mc"), HoplineTransports.BUILT_IN_TYPES)
    }

    @Test
    fun duplicateTypeIsRejectedAndFirstStaysRegistered() {
        val type = "fake-test-dup"
        val first = FakeProvider(type)
        val registration = HoplineTransports.register(first)
        try {
            assertFailsWith<IllegalArgumentException> {
                HoplineTransports.register(FakeProvider(type))
            }
            assertSame(first, HoplineTransports.forType(type))
            assertEquals(1, HoplineTransports.all().count { it.type == type })
        } finally {
            registration.close()
        }
        assertNull(HoplineTransports.forType(type))
    }

    @Test
    fun closingRegistrationTwiceIsHarmless() {
        val type = "fake-test-twice"
        val provider = FakeProvider(type)
        val registration = HoplineTransports.register(provider)
        registration.close()
        registration.close()
        assertNull(HoplineTransports.forType(type))
        assertEquals(0, HoplineTransports.all().count { it.type == type })
    }

    @Test
    fun inviteRoundTripKeepsAddOnEntryOrder() {
        val invite = HopInvite(
            name = "World",
            room = room,
            transports = listOf(
                Transport("lan", "192.168.1.2:25565"),
                Transport("demo-net", "host-1/AAAAAAAAAAAAAAAAAAAAAA"),
            ),
        )
        val decoded = HopInviteCodec.decode(HopInviteCodec.encode(invite))
        assertNotNull(decoded)
        assertEquals(invite.transports, decoded.transports)
        assertEquals(invite, decoded)
    }

    @Test
    fun routeCloseClosesTunnel() {
        var closeCalls = 0
        val tunnel = object : AutoCloseable {
            override fun close() {
                closeCalls++
            }
        }
        val route = TransportConnector.Route("127.0.0.1", 1234, "demo-net", null, tunnel)
        assertSame(tunnel, route.closeable)
        route.close()
        assertEquals(1, closeCalls)
        assertNull(TransportConnector.Route("h", 1, "lan", null).closeable)
    }

    @Test
    fun guestKeepsRegisteredAddOnTypesAndDropsUnknownOnes() {
        val offered = listOf(Transport("lan", "1.2.3.4:5"), Transport("fake-test-allowed", "x"), Transport("e4mc", "y"))
        assertEquals(listOf("lan"), TransportConnector.allowed(offered).map { it.type })
        val registration = HoplineTransports.register(FakeProvider("fake-test-allowed"))
        try {
            assertEquals(listOf("lan", "fake-test-allowed"), TransportConnector.allowed(offered).map { it.type })
        } finally {
            registration.close()
        }
    }
}
