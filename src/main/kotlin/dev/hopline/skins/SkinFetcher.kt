package dev.hopline.skins

import com.google.gson.JsonParser
import dev.hopline.util.arr
import dev.hopline.util.obj
import dev.hopline.util.str
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.net.http.HttpTimeoutException
import java.nio.charset.StandardCharsets
import java.time.Duration
import java.util.Base64
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

internal data class FetchedSkin(val png: ByteArray, val model: String, val sha256: String)

internal class SkinFetchException(val key: String) : Exception(key)

internal class SkinFetcher(
    private val http: HttpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(5))
        .followRedirects(HttpClient.Redirect.NORMAL)
        .build(),
    private val mojangApi: String = mojangUrl("api", "mojang.com"),
    private val sessionApi: String = mojangUrl("sessionserver", "mojang.com"),
    private val clock: () -> Long = System::currentTimeMillis,
    private val textureHosts: List<String> = listOf(
        mojangUrl("textures", "minecraft.net", "http") + "/",
        mojangUrl("textures", "minecraft.net") + "/",
    ),
) {

    private data class Cached(val at: Long, val skin: FetchedSkin?)

    private val cache = ConcurrentHashMap<String, Cached>()

    fun fromMojang(name: String): FetchedSkin {
        val key = name.lowercase(Locale.ROOT)
        val now = clock()
        val cached = cache[key]
        if (cached != null && now >= cached.at && now - cached.at < CACHE_MILLIS) {
            return cached.skin ?: throw SkinFetchException(ERROR_NOT_FOUND)
        }
        val skin = lookupMojang(name)
        cache[key] = Cached(now, skin)
        return skin ?: throw SkinFetchException(ERROR_NOT_FOUND)
    }

    fun fromUrl(url: String, model: String): FetchedSkin {
        if (!url.startsWith("https://")) throw SkinFetchException(ERROR_INVALID_URL)
        val normalizedModel = if (model == "slim") "slim" else "classic"
        return download(url, normalizedModel, ERROR_INVALID_URL)
    }

    private fun lookupMojang(name: String): FetchedSkin? {
        val encoded = URLEncoder.encode(name, StandardCharsets.UTF_8).replace("+", "%20")
        val profileReq = HttpRequest.newBuilder(URI.create("${mojangApi.trimEnd('/')}/users/profiles/minecraft/$encoded"))
            .timeout(REQUEST_TIMEOUT)
            .GET()
            .build()
        val profile = getJson(profileReq) ?: return null
        val id = profile.str("id") ?: return null

        val sessionReq = HttpRequest.newBuilder(
            URI.create("${sessionApi.trimEnd('/')}/session/minecraft/profile/$id"),
        )
            .timeout(REQUEST_TIMEOUT)
            .GET()
            .build()
        val session = getJson(sessionReq) ?: return null

        val texturesValue = session.arr("properties")
            ?.firstOrNull { el ->
                el.isJsonObject && el.asJsonObject.str("name") == "textures"
            }
            ?.asJsonObject
            ?.str("value")
            ?: return null

        val texturesJson = try {
            JsonParser.parseString(String(Base64.getDecoder().decode(texturesValue), StandardCharsets.UTF_8)).asJsonObject
        } catch (e: RuntimeException) {
            throw SkinFetchException(ERROR_NETWORK)
        }
        val skinObj = texturesJson.obj("textures")
            ?.obj("SKIN")
            ?: return null
        val url = skinObj.str("url") ?: return null
        val model = skinObj.obj("metadata")
            ?.str("model")
            ?.takeIf { it == "slim" }
            ?: "classic"

        if (textureHosts.none { url.startsWith(it) }) throw SkinFetchException(ERROR_INVALID)
        return download(url, model, ERROR_INVALID)
    }

    private fun getJson(request: HttpRequest): com.google.gson.JsonObject? {
        val response = send(request)
        val status = response.statusCode()
        if (status == 404 || status == 204) {
            closeQuietly(response)
            return null
        }
        if (status == 429) {
            closeQuietly(response)
            throw SkinFetchException(ERROR_RATE_LIMITED)
        }
        val bytes = response.body().use { readBody(it, MAX_JSON_BYTES, ERROR_NETWORK) }
        if (status != 200) throw SkinFetchException(ERROR_NETWORK)
        return try {
            JsonParser.parseString(String(bytes, StandardCharsets.UTF_8)).asJsonObject
        } catch (e: RuntimeException) {
            throw SkinFetchException(ERROR_NETWORK)
        }
    }

    private fun download(url: String, model: String, invalidKey: String): FetchedSkin {
        val uri = try {
            URI.create(url)
        } catch (e: IllegalArgumentException) {
            throw SkinFetchException(invalidKey)
        }
        val request = try {
            HttpRequest.newBuilder(uri).timeout(REQUEST_TIMEOUT).GET().build()
        } catch (e: IllegalArgumentException) {
            throw SkinFetchException(invalidKey)
        }
        val response = send(request)
        response.body().use { input ->
            if (response.statusCode() != 200) throw SkinFetchException(ERROR_NETWORK)
            val bytes = readBody(input, SkinValidator.MAX_BYTES, ERROR_TOO_BIG)
            SkinValidator.validate(bytes)?.let { throw SkinFetchException(it) }
            return FetchedSkin(bytes, model, SkinValidator.sha256Hex(bytes))
        }
    }

    private fun send(request: HttpRequest): HttpResponse<InputStream> {
        return try {
            http.send(request, HttpResponse.BodyHandlers.ofInputStream())
        } catch (e: HttpTimeoutException) {
            throw SkinFetchException(ERROR_TIMEOUT)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw SkinFetchException(ERROR_NETWORK)
        } catch (e: IOException) {
            throw SkinFetchException(ERROR_NETWORK)
        }
    }

    private fun readBody(input: InputStream, max: Int, overflowKey: String): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        try {
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                out.write(buffer, 0, n)
                if (out.size() > max) throw SkinFetchException(overflowKey)
            }
        } catch (e: SocketTimeoutException) {
            throw SkinFetchException(ERROR_TIMEOUT)
        } catch (e: IOException) {
            throw SkinFetchException(ERROR_NETWORK)
        }
        return out.toByteArray()
    }

    private fun closeQuietly(response: HttpResponse<InputStream>) {
        try {
            response.body().close()
        } catch (_: IOException) {
        }
    }

    companion object {
        private val REQUEST_TIMEOUT: Duration = Duration.ofSeconds(5)
        private const val CACHE_MILLIS = 60L * 60L * 1000L
        private const val MAX_JSON_BYTES = 1024 * 1024

        private const val ERROR_TOO_BIG = "hopline.skin.error.too_big"
        private const val ERROR_INVALID = "hopline.skin.error.invalid"
        private const val ERROR_INVALID_URL = "hopline.skin.error.invalid_url"
        private const val ERROR_NOT_FOUND = "hopline.skin.error.not_found"
        private const val ERROR_RATE_LIMITED = "hopline.skin.error.rate_limited"
        private const val ERROR_TIMEOUT = "hopline.skin.error.timeout"
        private const val ERROR_NETWORK = "hopline.skin.error.network"
    }
}

/**
 * Builds a Mojang URL at runtime (B54). Launchers for non-premium accounts (authlib-injector) rewrite
 * every string constant that holds a Mojang API URL in every loaded class, so a host running one sent
 * Hopline's skin lookups to its local proxy and no premium skin ever loaded. Joined at runtime, the
 * URL is never a constant in the class file and is left alone.
 */
internal fun mojangUrl(sub: String, domain: String, scheme: String = "https"): String =
    StringBuilder().append(scheme).append("://").append(sub).append('.').append(domain).toString()

