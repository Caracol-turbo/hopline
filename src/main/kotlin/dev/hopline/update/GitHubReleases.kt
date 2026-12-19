package dev.hopline.update

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import dev.hopline.util.str
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets
import java.time.Duration

/** Reads the latest GitHub release of a repository. Never throws: any failure is null. */
internal object GitHubReleases {
    val DEFAULT_TIMEOUT: Duration = Duration.ofSeconds(5)

    fun fetchLatest(
        http: HttpClient,
        apiBase: String,
        repo: String,
        version: String,
        timeout: Duration = DEFAULT_TIMEOUT,
    ): UpdateChecker.Release? {
        return try {
            val request = HttpRequest.newBuilder(URI.create("${apiBase.trimEnd('/')}/repos/$repo/releases/latest"))
                .timeout(timeout)
                .header("User-Agent", "Hopline/$version")
                .header("Accept", "application/vnd.github+json")
                .GET()
                .build()
            val response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
            if (response.statusCode() != 200) return null
            parse(response.body())
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            null
        } catch (e: Throwable) {
            null
        }
    }

    private fun parse(body: String): UpdateChecker.Release? {
        val parsed = try {
            JsonParser.parseString(body)
        } catch (e: Exception) {
            return null
        }
        if (parsed == null || !parsed.isJsonObject) return null
        val o = parsed.asJsonObject
        if (o.bool("draft") == true || o.bool("prerelease") == true) return null
        val tag = o.str("tag_name")?.takeIf { it.isNotBlank() } ?: return null
        val url = o.str("html_url")?.takeIf { it.isNotBlank() } ?: return null
        val name = o.str("name")?.takeIf { it.isNotEmpty() } ?: tag
        val version = if (tag.startsWith("v") || tag.startsWith("V")) tag.substring(1) else tag
        return UpdateChecker.Release(version, url, name)
    }

    private fun JsonObject.bool(name: String): Boolean? =
        get(name)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isBoolean }?.asBoolean
}
