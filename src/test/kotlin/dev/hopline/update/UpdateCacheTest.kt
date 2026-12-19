package dev.hopline.update

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.net.http.HttpClient
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class UpdateCacheTest {
    private lateinit var dir: Path
    private lateinit var server: HttpServer
    private val executor = Executors.newCachedThreadPool()
    private val requests = AtomicInteger(0)
    @Volatile
    private var status = 200
    @Volatile
    private var now = 1_700_000_000_000L

    private val hopline = UpdateChecker.Project("hopline", "Hopline", "Gnevoo/hopline", "hopline")

    @Volatile
    private var releaseJson =
        """{"tag_name":"v1.3.1","html_url":"https://github.com/Gnevoo/hopline/releases/tag/v1.3.1","name":"Hopline 1.3.1","draft":false,"prerelease":false}"""

    @BeforeTest
    fun setUp() {
        dir = Files.createTempDirectory("hopline-update-test")
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.setExecutor(executor)
        server.createContext("/") { exchange ->
            requests.incrementAndGet()
            try {
                if (status != 200) {
                    exchange.sendResponseHeaders(status, -1)
                } else {
                    val body = releaseJson.toByteArray(StandardCharsets.UTF_8)
                    exchange.responseHeaders.add("Content-Type", "application/json")
                    exchange.sendResponseHeaders(200, body.size.toLong())
                    exchange.responseBody.use { it.write(body) }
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
    }

    @AfterTest
    fun tearDown() {
        server.stop(0)
        executor.shutdownNow()
        dir.toFile().deleteRecursively()
    }

    private fun engine(installed: (String) -> String? = { if (it == "hopline") "1.3.0" else null }): UpdateEngine =
        UpdateEngine(
            http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build(),
            apiBase = "http://127.0.0.1:${server.address.port}",
            timeout = Duration.ofSeconds(2),
            now = { now },
            installed = installed,
        )

    private fun assertEmpty(cache: UpdateCache) {
        assertTrue(cache.enabled)
        assertEquals(0L, cache.checkedAt)
        assertTrue(cache.releases.isEmpty())
        assertTrue(cache.dismissed.isEmpty())
    }

    @Test
    fun roundTrip() {
        val file = dir.resolve("hopline/update-check.json")
        val release = UpdateChecker.Release("1.3.1", "https://github.com/Gnevoo/hopline/releases/tag/v1.3.1", "Hopline 1.3.1")
        val cache = UpdateCache(file)
        cache.enabled = false
        cache.checkedAt = 123456789L
        cache.releases["Gnevoo/hopline"] = release
        cache.dismissed["hopline"] = "1.3.1"
        cache.save()

        val loaded = UpdateCache.load(file)
        assertFalse(loaded.enabled)
        assertEquals(123456789L, loaded.checkedAt)
        assertEquals(release, loaded.releases["Gnevoo/hopline"])
        assertEquals("1.3.1", loaded.dismissed["hopline"])
        assertEquals(1, loaded.releases.size)
        assertEquals(1, loaded.dismissed.size)

        val text = Files.readString(file, StandardCharsets.UTF_8)
        assertTrue(text.contains("\"enabled\":false"), text)
        assertTrue(text.contains("\"checkedAt\":123456789"), text)
        assertTrue(text.contains("\"releases\":{\"Gnevoo/hopline\":{"), text)
        assertTrue(text.contains("\"dismissed\":{\"hopline\":\"1.3.1\"}"), text)
        // Atomic write leaves no temporary file behind.
        assertFalse(Files.exists(file.resolveSibling("update-check.json.tmp")))
    }

    @Test
    fun missingFileIsEmpty() {
        assertEmpty(UpdateCache.load(dir.resolve("does-not-exist.json")))
    }

    @Test
    fun corruptFileIsEmpty() {
        val file = dir.resolve("update-check.json")
        for (junk in listOf("{not json", "[]", "null", "\"text\"", """{"enabled":"yes"}""", """{"checkedAt":"soon"}""", """{"dismissed":[]}""")) {
            Files.writeString(file, junk, StandardCharsets.UTF_8)
            assertEmpty(UpdateCache.load(file))
        }
    }

    @Test
    fun cachedForTwentyFourHoursThenRefetched() {
        val file = dir.resolve("update-check.json")
        val cache = UpdateCache(file)
        val start = now

        val first = engine().run(cache, listOf(hopline), propertyEnabled = true, hoplineVersion = "1.0.0")
        assertEquals(1, requests.get())
        assertTrue(first.attempted)
        assertFalse(first.offline)
        assertEquals(1, first.updates.size)
        val update = first.updates[0]
        assertEquals("hopline", update.modId)
        assertEquals("Hopline", update.displayName)
        assertEquals("1.3.0", update.installed)
        assertEquals("1.3.1", update.release.version)
        assertEquals("Hopline 1.3.1", update.release.name)
        assertEquals("https://github.com/Gnevoo/hopline/releases/tag/v1.3.1", update.release.url)
        assertEquals("https://modrinth.com/mod/hopline", update.modrinthUrl)
        assertEquals("Hopline: update check: 1 update(s)", first.logLine)
        cache.save()

        now = start + 23 * HOUR
        val second = engine().run(cache, listOf(hopline), propertyEnabled = true, hoplineVersion = "1.0.0")
        assertEquals(1, requests.get(), "23 h after the check the cache is used: no request")
        assertFalse(second.attempted)
        assertEquals(UPDATE_LOG_CACHED, second.logLine)
        assertEquals(1, second.updates.size)
        assertEquals("1.3.1", second.updates[0].release.version)

        now = start + 25 * HOUR
        val third = engine().run(cache, listOf(hopline), propertyEnabled = true, hoplineVersion = "1.0.0")
        assertEquals(2, requests.get(), "25 h after the check the cache expired: refetch")
        assertTrue(third.attempted)
        assertEquals("Hopline: update check: 1 update(s)", third.logLine)
        assertEquals(now, cache.checkedAt)
    }

    @Test
    fun dismissedVersionHidesOnlyThatVersion() {
        val cache = UpdateCache(dir.resolve("update-check.json"))
        cache.checkedAt = now
        cache.releases["Gnevoo/hopline"] = UpdateChecker.Release("1.3.1", "https://example.test/1.3.1", "Hopline 1.3.1")
        cache.dismissed["hopline"] = "1.3.1"

        val hidden = engine().run(cache, listOf(hopline), propertyEnabled = true, hoplineVersion = "1.0.0")
        assertEquals(0, requests.get())
        assertTrue(hidden.updates.isEmpty())

        cache.releases["Gnevoo/hopline"] = UpdateChecker.Release("1.3.2", "https://example.test/1.3.2", "Hopline 1.3.2")
        val shown = engine().run(cache, listOf(hopline), propertyEnabled = true, hoplineVersion = "1.0.0")
        assertEquals(0, requests.get())
        assertEquals(1, shown.updates.size)
        assertEquals("1.3.2", shown.updates[0].release.version)
    }

    @Test
    fun dismissedOlderVersionDoesNotHideFetchedNewerRelease() {
        val cache = UpdateCache(dir.resolve("update-check.json"))
        cache.checkedAt = 0L
        cache.dismissed["hopline"] = "1.3.1"
        releaseJson = """{"tag_name":"v1.3.2","html_url":"https://github.com/Gnevoo/hopline/releases/tag/v1.3.2","name":"Hopline 1.3.2","draft":false,"prerelease":false}"""
        val result = engine().run(cache, listOf(hopline), propertyEnabled = true, hoplineVersion = "1.0.0")
        assertEquals(1, requests.get())
        assertEquals(1, result.updates.size)
        assertEquals("1.3.2", result.updates[0].release.version)
    }

    @Test
    fun disabledMakesNoRequest() {
        val cache = UpdateCache(dir.resolve("update-check.json"))
        cache.enabled = false
        cache.checkedAt = 0L
        val bySetting = engine().run(cache, listOf(hopline), propertyEnabled = true, hoplineVersion = "1.0.0")
        assertEquals(0, requests.get(), "disabled by the persisted setting: no request")
        assertTrue(bySetting.updates.isEmpty())
        assertFalse(bySetting.attempted)
        assertEquals(UPDATE_LOG_DISABLED, bySetting.logLine)

        val enabledCache = UpdateCache(dir.resolve("other.json"))
        enabledCache.checkedAt = 0L
        val byProperty = engine().run(enabledCache, listOf(hopline), propertyEnabled = false, hoplineVersion = "1.0.0")
        assertEquals(0, requests.get(), "disabled by the system property: no request")
        assertTrue(byProperty.updates.isEmpty())
        assertEquals(UPDATE_LOG_DISABLED, byProperty.logLine)
        assertEquals(0L, enabledCache.checkedAt)
    }

    @Test
    fun failedFetchKeepsPreviousCachedRelease() {
        val cache = UpdateCache(dir.resolve("update-check.json"))
        cache.checkedAt = now - 25 * HOUR
        cache.releases["Gnevoo/hopline"] = UpdateChecker.Release("1.3.1", "https://example.test/1.3.1", "Hopline 1.3.1")
        status = 500
        val result = engine().run(cache, listOf(hopline), propertyEnabled = true, hoplineVersion = "1.0.0")
        assertEquals(1, requests.get())
        assertTrue(result.attempted)
        assertTrue(result.offline)
        assertTrue(result.updates.isEmpty())
        assertEquals(UPDATE_LOG_OFFLINE, result.logLine)
        assertEquals("1.3.1", cache.releases["Gnevoo/hopline"]?.version)
        assertEquals(now, cache.checkedAt)
    }

    private companion object {
        const val HOUR = 60L * 60L * 1000L
    }
}
