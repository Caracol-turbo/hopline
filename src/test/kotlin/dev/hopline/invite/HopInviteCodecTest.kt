package dev.hopline.invite

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import dev.hopline.p2p.Candidate
import dev.hopline.p2p.Candidates
import dev.hopline.p2p.Endpoint
import dev.hopline.p2p.P2pSignal
import dev.hopline.p2p.relay.RelayMap
import dev.hopline.transport.Transport
import dev.hopline.util.Json
import java.net.InetAddress
import java.util.Base64
import java.util.zip.Deflater
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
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

    @Test
    fun formatTwoEmbedsTheP2pOfferAsAnObjectAndRoundTrips() {
        val offerJson = """{"v":1,"pub":"abc","cands":[{"kind":"local4","host":"192.0.2.10","port":51000}]}"""
        val withOffer = HopInvite(
            name = "My world",
            room = room,
            transports = listOf(Transport("lan", "192.0.2.10:51000"), Transport("p2p", offerJson)),
        )
        val code = HopInviteCodec.encode(withOffer)
        val payload = Base64.getUrlDecoder().decode(code.removePrefix(HopInviteCodec.PREFIX))
        assertEquals(0x02, payload[0].toInt())
        assertEquals(withOffer, HopInviteCodec.decode(code))
    }

    @Test
    fun decodesOldV1RawJsonInvite() {
        // Built the way the old encoder did: raw JSON, p2p addr as an escaped JSON string.
        val oldJson = """{"v":1,"name":"Old world","room":"$room","t":[{"type":"lan","addr":"192.0.2.10:51000"},{"type":"p2p","addr":"{\"v\":1,\"pub\":\"abc\",\"cands\":[{\"kind\":\"local4\",\"host\":\"192.0.2.10\",\"port\":51000}]}"}]}"""
        val code = HopInviteCodec.PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(oldJson.toByteArray(Charsets.UTF_8))
        val expected = HopInvite(
            name = "Old world",
            room = room,
            transports = listOf(
                Transport("lan", "192.0.2.10:51000"),
                Transport("p2p", """{"v":1,"pub":"abc","cands":[{"kind":"local4","host":"192.0.2.10","port":51000}]}"""),
            ),
        )
        assertEquals(expected, HopInviteCodec.decode(code))
    }

    @Test
    fun rejectsInflateBombOver64Kb() {
        val big = ByteArray(64 * 1024 + 1) { 'x'.code.toByte() }
        val code = HopInviteCodec.PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(byteArrayOf(0x02) + deflateRaw(big))
        assertNull(HopInviteCodec.decode(code))
    }

    @Test
    fun rejectsGarbageAfterFormatByte() {
        fun codeFor(bytes: ByteArray) = HopInviteCodec.PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        assertNull(HopInviteCodec.decode(codeFor(byteArrayOf(0x02))))
        assertNull(HopInviteCodec.decode(codeFor(byteArrayOf(0x02, 0x7B, 0x7D))))
        assertNull(HopInviteCodec.decode(codeFor(byteArrayOf(0x02, 0x00, 0x11, 0x22, 0x33))))
        val valid = Base64.getUrlDecoder().decode(HopInviteCodec.encode(invite).removePrefix(HopInviteCodec.PREFIX))
        assertNull(HopInviteCodec.decode(codeFor(valid.copyOf(valid.size - 3))))
        assertNull(HopInviteCodec.decode(codeFor(valid + byteArrayOf(0x5A))))
        for (b in 1..3) assertNull(HopInviteCodec.decode(codeFor(valid.copyOf(valid.size - b))))
    }

    @Test
    fun compactInviteIsMuchShorterForTheUserCase() {
        val invite = userCaseInvite()
        val before = v1Code(invite).length
        val after = HopInviteCodec.encode(invite).length
        assertTrue(after * 100 <= before * 60, "$before $after")
    }

    @Test
    fun compactInviteIsShorterForATypicalHost() {
        val invite = typicalInvite()
        val before = v1Code(invite).length
        val after = HopInviteCodec.encode(invite).length
        assertTrue(after < before, "$before $after")
    }

    private fun userCaseInvite(): HopInvite {
        val entries = listOf(
            Candidates.IfaceAddress("Ethernet", "Intel(R) Ethernet Connection", false, InetAddress.getByName("192.0.2.10")),
            Candidates.IfaceAddress("vEthernet (WSL)", "Hyper-V Virtual Ethernet Adapter", false, InetAddress.getByName("172.20.0.1")),
            Candidates.IfaceAddress("vEthernet (Default Switch)", "Hyper-V Virtual Ethernet Adapter", false, InetAddress.getByName("172.25.0.1")),
            Candidates.IfaceAddress("Tailscale", "Tailscale Tunnel", false, InetAddress.getByName("100.101.102.103")),
            Candidates.IfaceAddress("CloudflareWARP", "Cloudflare WARP", false, InetAddress.getByName("172.16.0.2")),
            Candidates.IfaceAddress("VirtualBox Host-Only Network", "VirtualBox Host-Only Ethernet Adapter", false, InetAddress.getByName("192.168.56.1")),
            Candidates.IfaceAddress("Ethernet 2", null, false, InetAddress.getByName("169.254.10.20")),
            Candidates.IfaceAddress("Ethernet", "Intel(R) Ethernet Connection", false, InetAddress.getByName("2001:db8::10")),
            Candidates.IfaceAddress("Ethernet", "Intel(R) Ethernet Connection", false, InetAddress.getByName("2001:db8::11")),
        )
        val kept = Candidates.selectAddresses(entries, InetAddress.getByName("192.0.2.10"))
        val candidates = kept.local6.map { Candidate("local6", Endpoint(it.hostAddress.substringBefore('%'), 51000)) } +
            listOf(
                Candidate("stun", Endpoint("198.51.100.50", 51000)),
                Candidate("stun", Endpoint("198.51.100.51", 51000)),
            ) +
            kept.local4.map { Candidate("local4", Endpoint(it.hostAddress, 51000)) }
        assertEquals(4, candidates.size)
        return HopInvite(
            name = "My world",
            room = room,
            transports = listOf(
                Transport("upnp", "198.51.100.60:51001"),
                Transport("lan", "192.0.2.10:51000"),
                p2pTransport(candidates),
            ),
        )
    }

    private fun typicalInvite(): HopInvite {
        val candidates = listOf(
            Candidate("local6", Endpoint("2001:db8::10", 25565)),
            Candidate("stun", Endpoint("198.51.100.50", 25565)),
            Candidate("local4", Endpoint("192.0.2.10", 25565)),
        )
        return HopInvite(
            name = "My world",
            room = room,
            transports = listOf(
                Transport("lan", "192.0.2.10:25565"),
                p2pTransport(candidates),
            ),
        )
    }

    private fun p2pTransport(candidates: List<Candidate>): Transport {
        val relay = assertNotNull(RelayMap.BUILTIN_RELAYS.firstOrNull { it.token != null }).url
        return P2pSignal.encodeOffer(
            pubKeyRaw = ByteArray(32) { (it + 1).toByte() },
            candidates = candidates,
            relayUrl = relay,
            relayId = ByteArray(32) { (it * 7 + 3).toByte() },
            voicePort = 24454,
        )
    }

    /** Format 1 (old encoder): raw UTF-8 JSON, transports as type and addr strings. */
    private fun v1Code(invite: HopInvite): String {
        val root = JsonObject()
        root.addProperty("v", 1)
        root.addProperty("name", invite.name.take(64))
        root.addProperty("room", invite.room)
        val transports = JsonArray()
        for (t in invite.transports) {
            val entry = JsonObject()
            entry.addProperty("type", t.type)
            entry.addProperty("addr", t.addr)
            transports.add(entry)
        }
        root.add("t", transports)
        val json = Json.compact.toJson(root).toByteArray(Charsets.UTF_8)
        return HopInviteCodec.PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(json)
    }

    private fun deflateRaw(data: ByteArray): ByteArray {
        val deflater = Deflater(Deflater.BEST_COMPRESSION, true)
        try {
            deflater.setInput(data)
            deflater.finish()
            val out = java.io.ByteArrayOutputStream(data.size)
            val buf = ByteArray(1024)
            while (!deflater.finished()) {
                val n = deflater.deflate(buf)
                if (n > 0) out.write(buf, 0, n)
            }
            return out.toByteArray()
        } finally {
            deflater.end()
        }
    }
}
