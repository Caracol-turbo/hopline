package dev.hopline.p2p.relay

import kotlin.test.assertNotEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpHeaders
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.Optional
import java.util.concurrent.CompletableFuture

/** Answers every probe with a fixed latency, recording the URIs it was asked for. */
private class FakeHttpClient(private val latencyMs: Long) : HttpClient() {
    val requested = java.util.Collections.synchronizedList(mutableListOf<URI>())

    override fun <T> sendAsync(request: HttpRequest, responseHandler: HttpResponse.BodyHandler<T>): CompletableFuture<HttpResponse<T>> {
        requested.add(request.uri())
        val response = object : HttpResponse<T> {
            override fun statusCode(): Int = 200
            override fun request(): HttpRequest = request
            override fun previousResponse(): Optional<HttpResponse<T>> = Optional.empty()
            override fun headers(): HttpHeaders = HttpHeaders.of(emptyMap<String, List<String>>()) { _, _ -> true }
            override fun body(): T? = null
            override fun sslSession(): Optional<javax.net.ssl.SSLSession> = Optional.empty()
            override fun uri(): URI = request.uri()
            override fun version(): HttpClient.Version = HttpClient.Version.HTTP_1_1
        }
        return CompletableFuture.completedFuture(response)
    }

    override fun <T> sendAsync(
        request: HttpRequest,
        responseHandler: HttpResponse.BodyHandler<T>,
        pushPromiseHandler: HttpResponse.PushPromiseHandler<T>?,
    ): CompletableFuture<HttpResponse<T>> = sendAsync(request, responseHandler)

    override fun <T> send(request: HttpRequest, responseHandler: HttpResponse.BodyHandler<T>): HttpResponse<T> =
        sendAsync(request, responseHandler).join()

    override fun cookieHandler(): Optional<java.net.CookieHandler> = Optional.empty()
    override fun connectTimeout(): Optional<java.time.Duration> = Optional.empty()
    override fun followRedirects(): HttpClient.Redirect = HttpClient.Redirect.NEVER
    override fun proxy(): Optional<java.net.ProxySelector> = Optional.empty()
    override fun sslContext(): javax.net.ssl.SSLContext = javax.net.ssl.SSLContext.getDefault()
    override fun sslParameters(): javax.net.ssl.SSLParameters = javax.net.ssl.SSLParameters()
    override fun authenticator(): Optional<java.net.Authenticator> = Optional.empty()
    override fun version(): HttpClient.Version = HttpClient.Version.HTTP_1_1
    override fun executor(): Optional<java.util.concurrent.Executor> = Optional.empty()
}

class RelayMapTest {
    private val heroku = "https://permalan-relay-us-dc67cf0360c9.herokuapp.com"

    private fun withProperties(relays: String?, token: String?, block: () -> Unit) {
        val previousRelays = System.getProperty("hopline.relays")
        val previousToken = System.getProperty("hopline.relay.token")
        if (relays == null) System.clearProperty("hopline.relays") else System.setProperty("hopline.relays", relays)
        if (token == null) System.clearProperty("hopline.relay.token") else System.setProperty("hopline.relay.token", token)
        try {
            block()
        } finally {
            if (previousRelays == null) System.clearProperty("hopline.relays") else System.setProperty("hopline.relays", previousRelays)
            if (previousToken == null) System.clearProperty("hopline.relay.token") else System.setProperty("hopline.relay.token", previousToken)
        }
    }

    @Test
    fun `built-in tokens go only to the built-in relay that owns them`() {
        withProperties(relays = null, token = null) {
            assertEquals(RelayMap.HEROKU_TOKEN, RelayMap.tokenFor(heroku))
            for (n0 in RelayMap.N0_PUBLIC_RELAYS) assertNull(RelayMap.tokenFor(n0))
            assertNull(RelayMap.tokenFor("https://evil.example"))
            assertEquals(RelayMap.HEROKU_TOKEN, RelayMap.tokenFor("$heroku/"))
            assertEquals(RelayMap.HEROKU_TOKEN, RelayMap.tokenFor("$heroku/some/path"))
            assertEquals(RelayMap.HEROKU_TOKEN, RelayMap.tokenFor("wss://permalan-relay-us-dc67cf0360c9.herokuapp.com:443/relay"))
            assertEquals(RelayMap.HEROKU_TOKEN, RelayMap.tokenFor("HTTPS://PERMALAN-RELAY-US-DC67CF0360C9.HEROKUAPP.COM"))
            assertNull(RelayMap.tokenFor("${heroku}evil.example"))
        }
    }

    @Test
    fun `configured relay list gets its token and nothing else`() {
        withProperties(relays = "http://127.0.0.1:18080", token = "t") {
            assertEquals("t", RelayMap.tokenFor("http://127.0.0.1:18080"))
            assertEquals("t", RelayMap.tokenFor("http://127.0.0.1:18080/"))
            assertNull(RelayMap.tokenFor(RelayMap.N0_PUBLIC_RELAYS.first()))
            assertNull(RelayMap.tokenFor("http://127.0.0.1:18081"))
            assertNull(RelayMap.tokenFor("https://evil.example"))
        }
    }

    @Test
    fun `built-in relay keeps its built-in token when the property is not set`() {
        withProperties(relays = "http://127.0.0.1:18080,$heroku", token = null) {
            assertEquals(RelayMap.HEROKU_TOKEN, RelayMap.tokenFor(heroku))
            assertNull(RelayMap.tokenFor("http://127.0.0.1:18080"))
            assertNull(RelayMap.tokenFor(RelayMap.N0_PUBLIC_RELAYS.first()))
        }
        withProperties(relays = "http://127.0.0.1:18080", token = "t") {
            assertEquals(RelayMap.HEROKU_TOKEN, RelayMap.tokenFor(heroku))
        }
    }

    private val herokuEu = "https://permalan-relay-eu-e2d78ce41923.herokuapp.com"

    @Test
    fun `the EU relay is an own relay with its own token`() {
        withProperties(relays = null, token = null) {
            assertTrue(RelayMap.isOwnRelay(herokuEu))
            assertTrue(herokuEu in RelayMap.relays())
            assertTrue(heroku in RelayMap.relays())
            assertEquals(RelayMap.HEROKU_EU_TOKEN, RelayMap.tokenFor(herokuEu))
            assertEquals(RelayMap.HEROKU_EU_TOKEN, RelayMap.tokenFor("wss://permalan-relay-eu-e2d78ce41923.herokuapp.com/relay"))
            assertNotEquals(RelayMap.HEROKU_TOKEN, RelayMap.HEROKU_EU_TOKEN)
        }
    }

    @Test
    fun `the fastest own relay wins between EU and US`() {
        val euUser = linkedMapOf(heroku to 140L, herokuEu to 40L, "https://euc1-1.relay.n0.iroh.link" to 30L)
        assertEquals(herokuEu, RelayMap.choose(euUser, "Europe/Madrid"))
        val usUser = linkedMapOf(heroku to 35L, herokuEu to 130L, "https://use1-1.relay.n0.iroh.link" to 30L)
        assertEquals(heroku, RelayMap.choose(usUser, "America/New_York"))
        // Only the EU relay answered: it is still preferred over n0's.
        val onlyEu = linkedMapOf(heroku to null, herokuEu to 60L, "https://euc1-1.relay.n0.iroh.link" to 25L)
        assertEquals(herokuEu, RelayMap.choose(onlyEu, "Europe/Madrid"))
    }

    @Test
    fun `choose prefers the relay in the PC's region for near ties`() {
        val latencies = linkedMapOf(heroku to 40L, "https://euc1-1.relay.n0.iroh.link" to 45L)
        assertEquals(heroku, RelayMap.choose(latencies, "America/New_York"))
        // Our own relay is preferred over n0's even when it is slightly slower.
        assertEquals(heroku, RelayMap.choose(latencies, "Europe/Madrid"))
        val clear = linkedMapOf(heroku to 30L, "https://euc1-1.relay.n0.iroh.link" to 120L)
        assertEquals(heroku, RelayMap.choose(clear, "Europe/Madrid"))
    }

    @Test
    fun `pickHome skips relays marked unhealthy unless all are`() {
        val a = "https://unhealthy-a.example"
        val b = "https://healthy-b.example"
        RelayMap.markUnhealthy(a, "test denial")
        val fake = FakeHttpClient(100L)
        assertEquals(b, RelayMap.pickHome(listOf(a, b), fake))
        assertTrue(fake.requested.isNotEmpty() && fake.requested.all { it.host == "healthy-b.example" }, "only the healthy relay should be probed")

        RelayMap.markUnhealthy(b, "test denial")
        val fake2 = FakeHttpClient(100L)
        assertEquals(a, RelayMap.pickHome(listOf(a, b), fake2), "all unhealthy: probes all and picks the first")
        assertEquals(setOf("unhealthy-a.example", "healthy-b.example"), fake2.requested.map { it.host }.toSet())
    }

    @Test
    fun `relay in the PC's timezone wins a near tie`() {
        // 30 vs 40 ms is 10 ms apart, inside max(15 ms, 15 %): EU wins from Madrid even though use1 is faster.
        val latencies = linkedMapOf<String, Long?>("use1" to 30L, "euc1" to 40L)
        assertEquals("euc1", RelayMap.choose(latencies, "Europe/Madrid"))
        assertEquals("use1", RelayMap.choose(latencies, "America/New_York"))
        assertEquals("use1", RelayMap.choose(latencies, "Asia/Tokyo"))
    }

    @Test
    fun `timezone regions map to relay regions`() {
        val latencies = linkedMapOf<String, Long?>("euc1" to 30L, "aps1" to 40L)
        assertEquals("aps1", RelayMap.choose(latencies, "Asia/Tokyo"))
        assertEquals("aps1", RelayMap.choose(latencies, "Australia/Sydney"))
        assertEquals("aps1", RelayMap.choose(latencies, "Pacific/Auckland"))
        assertEquals("euc1", RelayMap.choose(latencies, "Africa/Cairo"))
        assertEquals("euc1", RelayMap.choose(latencies, "America/New_York"))
    }

    @Test
    fun `n0 relay URLs are matched by region and other relays have no region`() {
        val n0 = linkedMapOf<String, Long?>(
            "https://use1-1.relay.n0.iroh.link" to 30L,
            "https://euc1-1.relay.n0.iroh.link" to 40L,
        )
        assertEquals("https://euc1-1.relay.n0.iroh.link", RelayMap.choose(n0, "Europe/Madrid"))
        val custom = linkedMapOf<String, Long?>(
            "https://relay.example.com" to 30L,
            "https://use1-1.relay.n0.iroh.link" to 40L,
        )
        assertEquals("https://relay.example.com", RelayMap.choose(custom, "America/New_York"))
        val n0Tie = linkedMapOf<String, Long?>(
            "https://use1-1.relay.n0.iroh.link" to 30L,
            "https://euc1-1.relay.n0.iroh.link" to 40L,
        )
        assertEquals("https://euc1-1.relay.n0.iroh.link", RelayMap.choose(n0Tie, "Europe/Madrid"))
    }

    @Test
    fun `chooseDetailed prefers our relay within 150 ms of n0's best`() {
        val n0Eu = RelayMap.BUILTIN_RELAYS[0].url
        val own = RelayMap.BUILTIN_RELAYS.last().url
        val latencies = linkedMapOf<String, Long?>(n0Eu to 47L, own to 118L)
        val pick = RelayMap.chooseDetailed(latencies, "Europe/Madrid")
        assertEquals(RelayMap.RelayPick(own, 118L, RelayMap.PickReason.PREFERRED), pick)
    }

    @Test
    fun `chooseDetailed picks n0's fastest when our relay is over 600 ms and more than 150 ms slower`() {
        val n0Eu = RelayMap.BUILTIN_RELAYS[0].url
        val own = "https://relay.example.com"
        val latencies = linkedMapOf<String, Long?>(n0Eu to 40L, own to 650L)
        val pick = RelayMap.chooseDetailed(latencies, "Europe/Madrid")
        assertEquals(RelayMap.RelayPick(n0Eu, 40L, RelayMap.PickReason.FASTEST), pick)
    }

    @Test
    fun `chooseDetailed prefers our relay under 600 ms even when n0 is much faster`() {
        val n0Eu = RelayMap.BUILTIN_RELAYS[0].url
        val own = RelayMap.BUILTIN_RELAYS.last().url
        val latencies = linkedMapOf<String, Long?>(n0Eu to 108L, own to 469L)
        val pick = RelayMap.chooseDetailed(latencies, "Europe/Madrid")
        assertEquals(RelayMap.RelayPick(own, 469L, RelayMap.PickReason.PREFERRED), pick)
    }

    @Test
    fun `chooseDetailed prefers our relay over 600 ms when it is within 150 ms of n0's best`() {
        val n0Eu = RelayMap.BUILTIN_RELAYS[0].url
        val own = RelayMap.BUILTIN_RELAYS.last().url
        val latencies = linkedMapOf<String, Long?>(n0Eu to 500L, own to 640L)
        val pick = RelayMap.chooseDetailed(latencies, "Europe/Madrid")
        assertEquals(RelayMap.RelayPick(own, 640L, RelayMap.PickReason.PREFERRED), pick)
    }

    @Test
    fun `chooseDetailed ignores our relay when it does not answer`() {
        val n0Eu = RelayMap.BUILTIN_RELAYS[0].url
        val own = RelayMap.BUILTIN_RELAYS.last().url
        val latencies = linkedMapOf<String, Long?>(own to null, n0Eu to 47L)
        val pick = RelayMap.chooseDetailed(latencies, "Europe/Madrid")
        assertEquals(RelayMap.RelayPick(n0Eu, 47L, RelayMap.PickReason.FASTEST), pick)
    }

    @Test
    fun `chooseDetailed prefers the fastest of our own relays`() {
        val latencies = linkedMapOf<String, Long?>("https://a.example.com" to 90L, "https://b.example.com" to 95L)
        val pick = RelayMap.chooseDetailed(latencies, "Europe/Madrid")
        assertEquals(RelayMap.RelayPick("https://a.example.com", 90L, RelayMap.PickReason.PREFERRED), pick)
    }

    @Test
    fun `chooseDetailed reports no reply with the first key and no latency`() {
        val latencies = linkedMapOf<String, Long?>("https://a.example.com" to null, "https://b.example.com" to null)
        val pick = RelayMap.chooseDetailed(latencies, "Europe/Madrid")
        assertEquals(RelayMap.RelayPick("https://a.example.com", null, RelayMap.PickReason.NO_REPLY), pick)
        assertNull(RelayMap.chooseDetailed(emptyMap(), "Europe/Madrid"))
    }

    @Test
    fun `isOwnRelay is true for our relays and false for n0's and non-URLs`() {
        assertFalse(RelayMap.isOwnRelay(RelayMap.BUILTIN_RELAYS[0].url))
        assertTrue(RelayMap.isOwnRelay(RelayMap.BUILTIN_RELAYS.last().url))
        assertTrue(RelayMap.isOwnRelay("https://relay.example.com"))
        assertFalse(RelayMap.isOwnRelay("eu"))
    }

    @Test
    fun `a clearly faster relay wins regardless of timezone`() {
        assertEquals("use1", RelayMap.choose(linkedMapOf("euc1" to 200L, "use1" to 40L), "Europe/Madrid"))
        // 200 vs 240 ms is 20 %, outside the 15 % band.
        assertEquals("use1", RelayMap.choose(linkedMapOf("use1" to 200L, "euc1" to 240L), "Europe/Madrid"))
        // 200 vs 230 ms is 15 %, inside the band.
        assertEquals("euc1", RelayMap.choose(linkedMapOf("use1" to 200L, "euc1" to 230L), "Europe/Madrid"))
        // 10 vs 24 ms is inside the 15 ms floor, 10 vs 26 ms is outside it.
        assertEquals("euc1", RelayMap.choose(linkedMapOf("use1" to 10L, "euc1" to 24L), "Europe/Madrid"))
        assertEquals("use1", RelayMap.choose(linkedMapOf("use1" to 10L, "euc1" to 26L), "Europe/Madrid"))
    }

    @Test
    fun `pacingFor gives n0 pacing to n0 relays and unknown ones, fast pacing to any other`() {
        val previousRate = System.getProperty("hopline.relay.rateKBps")
        System.clearProperty("hopline.relay.rateKBps")
        try {
            assertEquals(RelayMap.N0_PACING, RelayMap.pacingFor(null))
            assertEquals(RelayMap.N0_PACING, RelayMap.pacingFor("https://euc1-1.relay.n0.iroh.link"))
            assertEquals(RelayMap.N0_PACING, RelayMap.pacingFor("not a url"))
            assertEquals(RelayMap.FAST_PACING, RelayMap.pacingFor(RelayMap.BUILTIN_RELAYS.last().url))
            assertEquals(RelayMap.FAST_PACING, RelayMap.pacingFor("https://relay.example.com"))
        } finally {
            if (previousRate == null) System.clearProperty("hopline.relay.rateKBps") else System.setProperty("hopline.relay.rateKBps", previousRate)
        }
    }

    @Test
    fun `the rate override applies to any relay`() {
        val previousRate = System.getProperty("hopline.relay.rateKBps")
        System.setProperty("hopline.relay.rateKBps", "300")
        try {
            val pacing = RelayMap.pacingFor("https://euc1-1.relay.n0.iroh.link")
            assertEquals(307_200, pacing.bytesPerSec)
            assertEquals(38_400, pacing.burstBytes)
            assertEquals(25, pacing.sendWindow)
            assertEquals(12_800L, pacing.inboundBytes)
            assertEquals(0.32, pacing.minFactor, 1e-9)
            assertEquals(pacing, RelayMap.pacingFor("https://relay.example.com"), "applies to any relay")
            assertEquals(pacing, RelayMap.pacingFor(null), "applies to an unknown relay too")
        } finally {
            if (previousRate == null) System.clearProperty("hopline.relay.rateKBps") else System.setProperty("hopline.relay.rateKBps", previousRate)
        }
    }

    @Test
    fun `none answered uses the first relay`() {
        assertEquals("use1", RelayMap.choose(linkedMapOf("use1" to null, "euc1" to null), "Europe/Madrid"))
        assertEquals("use1", RelayMap.choose(linkedMapOf("euc1" to null, "use1" to 40L), "Europe/Madrid"))
        assertNull(RelayMap.choose(emptyMap(), "Europe/Madrid"))
    }
}
