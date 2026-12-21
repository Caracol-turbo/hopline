package dev.hopline.p2p

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import org.junit.jupiter.api.io.TempDir
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.nio.file.Path
import java.util.concurrent.TimeUnit

class VoiceBridgeTest {
    @AfterEach
    fun reset() {
        VoiceChat.testInstalled = null
        VoiceChat.testHostPort = null
        VoiceChat.testGuestPort = null
        VoiceMods.testInstalled = null
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    fun `voice datagrams travel both ways over the p2p session`(@TempDir tempDir: Path) {
        val loopback = InetAddress.getLoopbackAddress()
        // Stand-in for the host's voice server: echoes every packet, reversed.
        val voiceServer = DatagramSocket(InetSocketAddress(loopback, 0))
        val echo = Thread {
            val buf = ByteArray(2048)
            while (!voiceServer.isClosed) {
                try {
                    val p = DatagramPacket(buf, buf.size)
                    voiceServer.receive(p)
                    val reply = p.data.copyOf(p.length).reversedArray()
                    voiceServer.send(DatagramPacket(reply, reply.size, p.socketAddress))
                } catch (_: Exception) {
                    break
                }
            }
        }.apply { isDaemon = true; start() }

        val guestPort = DatagramSocket(0).use { it.localPort }
        VoiceChat.testInstalled = true
        VoiceChat.testHostPort = voiceServer.localPort
        VoiceChat.testGuestPort = guestPort

        val backend = FolderSignalStore(tempDir.resolve("cloud"))
        val roomId = "world-voice"
        val gamePort = ServerSocket(0).use { it.localPort }
        val host = P2pHost(
            store = backend,
            roomId = roomId,
            lanPort = gamePort,
            keyFile = tempDir.resolve("p2p-key"),
            stunServers = emptyList(),
            includeLoopback = true,
            candidateTransform = { cands -> cands.filter { it.endpoint.host == "127.0.0.1" } },
        )
        val offer = host.start()
        assertNotNull(offer)
        assertEquals(voiceServer.localPort, P2pSignal.decodeOfferJson(offer!!.addr)?.voice)
        val client = P2pClient(
            store = backend,
            roomId = roomId,
            offer = offer,
            stunServers = emptyList(),
            peerName = "Alex",
            includeLoopback = true,
            candidateTransform = { cands -> cands.filter { it.endpoint.host == "127.0.0.1" } },
        )
        try {
            assertNotNull(client.connect(timeoutMs = 12_000L))
            DatagramSocket(InetSocketAddress(loopback, 0)).use { voiceClient ->
                voiceClient.soTimeout = 1_000
                val sent = ByteArray(600) { it.toByte() }
                var got: ByteArray? = null
                // The first packets may arrive before the bridges are up; retry a few times.
                for (attempt in 0 until 10) {
                    voiceClient.send(DatagramPacket(sent, sent.size, loopback, guestPort))
                    try {
                        val p = DatagramPacket(ByteArray(2048), 2048)
                        voiceClient.receive(p)
                        got = p.data.copyOf(p.length)
                        break
                    } catch (_: SocketTimeoutException) {
                    }
                }
                assertNotNull(got, "The voice reply should come back through the bridge")
                assertArrayEquals(sent.reversedArray(), got)
            }
        } finally {
            client.close()
            host.stop()
            voiceServer.close()
            echo.join(2_000)
        }
    }
}

class VoiceChannelsTest {
    @AfterEach
    fun reset() {
        VoiceMods.testInstalled = null
        VoiceMods.testHostPorts = null
        VoiceMods.testGuestPorts = null
    }

    private fun echoServer(transform: (ByteArray) -> ByteArray): DatagramSocket {
        val server = DatagramSocket(InetSocketAddress(InetAddress.getLoopbackAddress(), 0))
        Thread {
            val buf = ByteArray(2048)
            while (!server.isClosed) {
                try {
                    val p = DatagramPacket(buf, buf.size)
                    server.receive(p)
                    val reply = transform(p.data.copyOf(p.length))
                    server.send(DatagramPacket(reply, reply.size, p.socketAddress))
                } catch (_: Exception) {
                    break
                }
            }
        }.apply { isDaemon = true; start() }
        return server
    }

    // Each voice client keeps its own socket for the whole test: a socket closed after one round trip can have its
    // port handed to the next one, which then receives the first bridge's late replies.
    private fun roundTrip(voiceClient: DatagramSocket, guestPort: Int, sent: ByteArray, expected: ByteArray): ByteArray? {
        val loopback = InetAddress.getLoopbackAddress()
        voiceClient.soTimeout = 1_000
        var last: ByteArray? = null
        for (attempt in 0 until 10) {
            voiceClient.send(DatagramPacket(sent, sent.size, loopback, guestPort))
            try {
                val p = DatagramPacket(ByteArray(2048), 2048)
                voiceClient.receive(p)
                last = p.data.copyOf(p.length)
                if (last.contentEquals(expected)) return last
            } catch (_: SocketTimeoutException) {
            }
        }
        return last
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    fun `two voice mods use their own datagram channels`(@TempDir tempDir: Path) {
        val svcServer = echoServer { it.reversedArray() }
        val plasmoServer = echoServer { it + byteArrayOf(0x7F) }
        val svcGuest = DatagramSocket(0).use { it.localPort }
        val plasmoGuest = DatagramSocket(0).use { it.localPort }
        VoiceMods.testInstalled = setOf(VoiceMod.SVC, VoiceMod.PLASMO)
        VoiceMods.testHostPorts = mapOf(VoiceMod.SVC to svcServer.localPort, VoiceMod.PLASMO to plasmoServer.localPort)
        VoiceMods.testGuestPorts = mapOf(VoiceMod.SVC to svcGuest, VoiceMod.PLASMO to plasmoGuest)

        val backend = FolderSignalStore(tempDir.resolve("cloud"))
        val gamePort = ServerSocket(0).use { it.localPort }
        val host = P2pHost(
            store = backend,
            roomId = "world-voice2",
            lanPort = gamePort,
            keyFile = tempDir.resolve("p2p-key"),
            stunServers = emptyList(),
            includeLoopback = true,
            candidateTransform = { cands -> cands.filter { it.endpoint.host == "127.0.0.1" } },
        )
        val offer = host.start()
        assertNotNull(offer)
        val decoded = P2pSignal.decodeOfferJson(offer!!.addr)
        assertEquals(
            listOf(VoiceSpec("svc", svcServer.localPort, 0), VoiceSpec("plasmo", plasmoServer.localPort, 1)),
            decoded?.vc,
        )
        assertEquals(svcServer.localPort, decoded?.voice)
        val client = P2pClient(
            store = backend,
            roomId = "world-voice2",
            offer = offer,
            stunServers = emptyList(),
            peerName = "Alex",
            includeLoopback = true,
            candidateTransform = { cands -> cands.filter { it.endpoint.host == "127.0.0.1" } },
        )
        try {
            assertNotNull(client.connect(timeoutMs = 12_000L))
            val sent = ByteArray(300) { it.toByte() }
            val loopback = InetAddress.getLoopbackAddress()
            DatagramSocket(InetSocketAddress(loopback, 0)).use { svcClient ->
                DatagramSocket(InetSocketAddress(loopback, 0)).use { plasmoClient ->
                    val svcWant = sent.reversedArray()
                    val plasmoWant = sent + byteArrayOf(0x7F)
                    assertArrayEquals(svcWant, roundTrip(svcClient, svcGuest, sent, svcWant), "channel 0 reaches only the SVC server")
                    assertArrayEquals(plasmoWant, roundTrip(plasmoClient, plasmoGuest, sent, plasmoWant), "channel 1 reaches only the Plasmo server")
                }
            }
        } finally {
            client.close()
            host.stop()
            svcServer.close()
            plasmoServer.close()
        }
    }
}
