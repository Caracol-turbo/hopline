package dev.hopline.p2p

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

class VoiceModsTest {
    @AfterEach
    fun reset() {
        VoiceMods.testInstalled = null
        VoiceMods.testHostPorts = null
        VoiceMods.testGuestPorts = null
        VoiceMods.testConfigDir = null
        VoiceStatus.hosting = emptyList()
        VoiceStatus.guestBridges = emptyList()
        VoiceStatus.connectedAsGuest = false
        VoiceStatus.guestFailed = emptyList()
        VoiceStatus.guestNoticePending = false
        VoiceStatus.hostAddOnBridges.clear()
    }

    @Test
    fun `plasmo port is read from the host section`() {
        val toml = """
            # comment
            [general]
            port = 1111
            [host]
            ip = "0.0.0.0"
            # port = 2222
            port = 3333 # trailing
            [other]
            port = 4444
        """.trimIndent()
        assertEquals(3333, parsePlasmoPort(toml, 25565))
    }

    @Test
    fun `plasmo port falls back to the game port`() {
        assertEquals(25565, parsePlasmoPort("[host]\nport = 0\n", 25565))
        assertEquals(25565, parsePlasmoPort(null, 25565))
        assertEquals(25565, parsePlasmoPort("", 25565))
        assertEquals(25565, parsePlasmoPort("[host]\nip = \"x\"\n[other]\nport = 99\n", 25565))
        assertEquals(25565, parsePlasmoPort("[general]\nport = 99\n", 25565))
        assertEquals(25565, parsePlasmoPort("[host]\nport = 70000\n", 25565))
        assertEquals(25565, parsePlasmoPort("[host]\nport = abc\n", 25565))
    }

    @Test
    fun `plasmo port reads the config file`(@TempDir dir: Path) {
        VoiceMods.testConfigDir = dir
        assertEquals(25565, VoiceMods.plasmoPort(25565))
        Files.createDirectories(dir.resolve("plasmovoice"))
        Files.writeString(dir.resolve("plasmovoice").resolve("config.toml"), "[host]\nport = 4000\n")
        assertEquals(4000, VoiceMods.plasmoPort(25565))
    }

    @Test
    fun `host endpoints list each installed mod once`() {
        VoiceMods.testInstalled = setOf(VoiceMod.SVC, VoiceMod.PLASMO)
        VoiceMods.testHostPorts = mapOf(VoiceMod.SVC to 24454, VoiceMod.PLASMO to 25565)
        assertEquals(
            listOf(VoiceEndpointInternal(VoiceMod.SVC, 24454), VoiceEndpointInternal(VoiceMod.PLASMO, 25565)),
            VoiceMods.hostEndpoints(25565),
        )
        VoiceMods.testHostPorts = mapOf(VoiceMod.SVC to 25565, VoiceMod.PLASMO to 25565)
        assertEquals(listOf(VoiceEndpointInternal(VoiceMod.SVC, 25565)), VoiceMods.hostEndpoints(25565))
        VoiceMods.testInstalled = emptySet()
        assertTrue(VoiceMods.hostEndpoints(25565).isEmpty())
    }

    @Test
    fun `offer round trip keeps vc and drops bad entries`() {
        val pub = ByteArray(Crypto.PUBLIC_KEY_SIZE) { 1 }
        val offer = P2pSignal.encodeOffer(
            pub, emptyList(), voicePort = 24454,
            voices = listOf(VoiceSpec("svc", 24454, 0), VoiceSpec("plasmo", 25565, 1), VoiceSpec("future", 1234, 5)),
        )
        val decoded = P2pSignal.decodeOffer(offer)!!
        assertEquals(24454, decoded.voice)
        assertEquals(3, decoded.vc!!.size)

        val json = offer.addr.replace("\"ch\":5", "\"ch\":9").replace("\"port\":25565", "\"port\":0")
        assertEquals(listOf(VoiceSpec("svc", 24454, 0)), P2pSignal.decodeOfferJson(json)!!.vc)

        val old = P2pSignal.encodeOffer(pub, emptyList(), voicePort = 24454)
        assertTrue(!old.addr.contains("\"vc\""))
        val oldDecoded = P2pSignal.decodeOffer(old)!!
        assertNull(oldDecoded.vc)
        assertEquals(24454, oldDecoded.voice)
    }

    @Test
    fun `status line covers none, hosting and guest`() {
        assertEquals("hopline.status.voice.none", VoiceStatus.line { false }!!.key)
        VoiceStatus.hosting = listOf(VoiceEndpointInternal(VoiceMod.SVC, 24454), VoiceEndpointInternal(VoiceMod.PLASMO, 25565))
        val host = VoiceStatus.line { true }!!
        assertEquals("hopline.status.voice.list", host.key)
        assertEquals(listOf("Simple Voice Chat (UDP 24454), Plasmo Voice (UDP 25565)"), host.args)
        VoiceStatus.hosting = emptyList()
        VoiceStatus.guestBridges = listOf(VoiceEndpointInternal(VoiceMod.SVC, 24454))
        assertEquals(
            listOf("Simple Voice Chat \u2714, Plasmo Voice: host has none"),
            VoiceStatus.line { true }!!.args,
        )
        assertNotNull(VoiceStatus.line { true })
    }

    @Test
    fun `guest notice is printed once and says when the local port is busy`() {
        VoiceStatus.connectedAsGuest = true
        VoiceStatus.guestFailed = listOf(VoiceEndpointInternal(VoiceMod.PLASMO, 25565))
        VoiceStatus.guestNoticePending = true
        val notice = VoiceStatus.takeGuestNotice { it == VoiceMod.PLASMO }
        assertNotNull(notice)
        assertEquals(listOf("Plasmo Voice: UDP 25565 busy here"), notice!!.args)
        assertEquals(null, VoiceStatus.takeGuestNotice { it == VoiceMod.PLASMO })
    }

    @Test
    fun `no guest notice without a voice mod installed here`() {
        VoiceStatus.connectedAsGuest = true
        VoiceStatus.guestNoticePending = true
        assertEquals(null, VoiceStatus.takeGuestNotice { false })
        assertEquals(false, VoiceStatus.guestNoticePending)
    }

    @Test
    fun `host row counts guests whose voice runs through an add-on route`() {
        VoiceStatus.hosting = listOf(VoiceEndpointInternal(VoiceMod.SVC, 24454))
        VoiceStatus.reportHostBridge(VoiceMod.SVC, "steam-test", true)
        VoiceStatus.reportHostBridge(VoiceMod.SVC, "steam-test", true)
        assertEquals(listOf("Simple Voice Chat (UDP 24454, 2 via steam-test)"), VoiceStatus.line { true }!!.args)
        VoiceStatus.reportHostBridge(VoiceMod.SVC, "steam-test", false)
        VoiceStatus.reportHostBridge(VoiceMod.SVC, "steam-test", false)
        VoiceStatus.reportHostBridge(VoiceMod.SVC, "steam-test", false)
        assertEquals(listOf("Simple Voice Chat (UDP 24454)"), VoiceStatus.line { true }!!.args)
    }
}
