package dev.hopline.update

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.net.http.HttpClient
import java.nio.charset.StandardCharsets
import java.time.Duration
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** GitHub release parsing against a local HttpServer on 127.0.0.1: no real GitHub requests. */
class GitHubReleasesTest {
    private lateinit var server: HttpServer
    private lateinit var base: String
    private val executor = Executors.newCachedThreadPool()
    private val userAgent = AtomicReference<String?>(null)
    private val accept = AtomicReference<String?>(null)
    private val http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build()

    @BeforeTest
    fun setUp() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.setExecutor(executor)
        server.createContext("/") { exchange ->
            try {
                when (exchange.requestURI.path) {
                    "/repos/test/sample/releases/latest" -> {
                        userAgent.set(exchange.requestHeaders.getFirst("User-Agent"))
                        accept.set(exchange.requestHeaders.getFirst("Accept"))
                        respond(
                            exchange, 200,
                            """{"tag_name":"v1.3.1","html_url":"https://github.com/test/sample/releases/tag/v1.3.1","name":"Hopline 1.3.1","draft":false,"prerelease":false}""",
                        )
                    }
                    "/repos/test/nameless/releases/latest" ->
                        respond(
                            exchange, 200,
                            """{"tag_name":"v2.0.0","html_url":"https://github.com/test/nameless/releases/tag/v2.0.0","name":null,"draft":false,"prerelease":false}""",
                        )
                    "/repos/test/draft/releases/latest" ->
                        respond(
                            exchange, 200,
                            """{"tag_name":"v9.9.9","html_url":"https://github.com/test/draft/releases/tag/v9.9.9","name":"Draft","draft":true,"prerelease":false}""",
                        )
                    "/repos/test/prerelease/releases/latest" ->
                        respond(
                            exchange, 200,
                            """{"tag_name":"v9.9.9","html_url":"https://github.com/test/prerelease/releases/tag/v9.9.9","name":"Pre","draft":false,"prerelease":true}""",
                        )
                    "/repos/test/forbidden/releases/latest" -> respond(exchange, 403, "{}")
                    "/repos/test/missing/releases/latest" -> respond(exchange, 404, "{}")
                    "/repos/test/garbage/releases/latest" -> respond(exchange, 200, "{not json")
                    "/repos/test/slow/releases/latest" -> {
                        try {
                            Thread.sleep(7000)
                        } catch (_: InterruptedException) {
                        }
                        respond(
                            exchange, 200,
                            """{"tag_name":"v1.0.0","html_url":"https://github.com/test/slow","name":"Slow"}""",
                        )
                    }
                    else -> respond(exchange, 404, "{}")
                }
            } catch (_: Exception) {
            } finally {
                try {
                    exchange.close()
                } catch (_: Exception) {
                }
            }
        }
        server.start()
        base = "http://127.0.0.1:${server.address.port}"
    }

    @AfterTest
    fun tearDown() {
        server.stop(0)
        executor.shutdownNow()
    }

    private fun respond(exchange: HttpExchange, status: Int, body: String) {
        val bytes = body.toByteArray(StandardCharsets.UTF_8)
        exchange.responseHeaders.add("Content-Type", "application/json")
        exchange.sendResponseHeaders(status, bytes.size.toLong())
        exchange.responseBody.use { it.write(bytes) }
    }

    @Test
    fun sampleReleaseIsParsed() {
        val release = GitHubReleases.fetchLatest(http, base, "test/sample", "1.0.0")
        assertEquals(
            UpdateChecker.Release(
                "1.3.1",
                "https://github.com/test/sample/releases/tag/v1.3.1",
                "Hopline 1.3.1",
            ),
            release,
        )
    }

    @Test
    fun sendsHoplineUserAgentAndAcceptHeader() {
        GitHubReleases.fetchLatest(http, base, "test/sample", "1.2.3")
        val ua = userAgent.get()
        assertTrue(ua != null && ua.startsWith("Hopline/"), "User-Agent was $ua")
        assertEquals("Hopline/1.2.3", ua)
        assertEquals("application/vnd.github+json", accept.get())
    }

    @Test
    fun trailingSlashInBaseIsAccepted() {
        val release = GitHubReleases.fetchLatest(http, "$base/", "test/sample", "1.0.0")
        assertEquals("1.3.1", release?.version)
    }

    @Test
    fun nullNameFallsBackToTag() {
        val release = GitHubReleases.fetchLatest(http, base, "test/nameless", "1.0.0")
        assertEquals(UpdateChecker.Release("2.0.0", "https://github.com/test/nameless/releases/tag/v2.0.0", "v2.0.0"), release)
    }

    @Test
    fun draftIsIgnored() {
        assertNull(GitHubReleases.fetchLatest(http, base, "test/draft", "1.0.0"))
    }

    @Test
    fun prereleaseIsIgnored() {
        assertNull(GitHubReleases.fetchLatest(http, base, "test/prerelease", "1.0.0"))
    }

    @Test
    fun forbiddenIsNull() {
        assertNull(GitHubReleases.fetchLatest(http, base, "test/forbidden", "1.0.0"))
    }

    @Test
    fun missingIsNull() {
        assertNull(GitHubReleases.fetchLatest(http, base, "test/missing", "1.0.0"))
    }

    @Test
    fun unparsableBodyIsNull() {
        assertNull(GitHubReleases.fetchLatest(http, base, "test/garbage", "1.0.0"))
    }

    @Test
    fun invalidBaseIsNullAndNeverThrows() {
        assertNull(GitHubReleases.fetchLatest(http, "not a url", "test/sample", "1.0.0"))
    }

    @Test
    fun slowServerTimesOut() {
        val started = System.nanoTime()
        val release = GitHubReleases.fetchLatest(http, base, "test/slow", "1.0.0", Duration.ofSeconds(1))
        val elapsedMs = (System.nanoTime() - started) / 1_000_000
        assertNull(release)
        assertTrue(elapsedMs < 6000, "took $elapsedMs ms")
    }
}
