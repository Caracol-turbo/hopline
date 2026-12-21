package dev.hopline.api.transport

import dev.hopline.p2p.VoiceMod
import dev.hopline.p2p.VoiceMods
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HoplineVoiceTest {
    @AfterTest
    fun reset() {
        VoiceMods.testInstalled = null
        VoiceMods.testHostPorts = null
    }

    @Test
    fun `installedLocally maps mod names`() {
        VoiceMods.testInstalled = setOf(VoiceMod.PLASMO)
        assertTrue(HoplineVoice.installedLocally("plasmo"))
        assertFalse(HoplineVoice.installedLocally("svc"))
        assertFalse(HoplineVoice.installedLocally("nope"))
    }

    @Test
    fun `hostEndpoints exposes plain endpoints`() {
        VoiceMods.testInstalled = setOf(VoiceMod.SVC, VoiceMod.PLASMO)
        VoiceMods.testHostPorts = mapOf(VoiceMod.SVC to 24454, VoiceMod.PLASMO to 25565)
        assertEquals(listOf(VoiceEndpoint("svc", 24454), VoiceEndpoint("plasmo", 25565)), HoplineVoice.hostEndpoints(25565))
    }
}
