package dev.hopline.update

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import dev.hopline.util.Json
import dev.hopline.util.str
import java.nio.charset.StandardCharsets
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

/**
 * On-disk update-check state: `<gameDir>/hopline/update-check.json`.
 * A missing or corrupt file is an empty cache. Saves atomically through a temporary file.
 */
internal class UpdateCache(val file: Path) {
    var enabled: Boolean = true
    var checkedAt: Long = 0L
    val releases: MutableMap<String, UpdateChecker.Release> = LinkedHashMap()
    val dismissed: MutableMap<String, String> = LinkedHashMap()

    fun copy(): UpdateCache {
        val out = UpdateCache(file)
        out.enabled = enabled
        out.checkedAt = checkedAt
        out.releases.putAll(releases)
        out.dismissed.putAll(dismissed)
        return out
    }

    fun save() {
        val json = toJson()
        val target = file.toAbsolutePath()
        val parent = target.parent
        if (parent != null) Files.createDirectories(parent)
        val tmp = target.resolveSibling(target.fileName.toString() + ".tmp")
        Files.writeString(tmp, json, StandardCharsets.UTF_8)
        try {
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (e: AtomicMoveNotSupportedException) {
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private fun toJson(): String {
        val root = JsonObject()
        root.addProperty("enabled", enabled)
        root.addProperty("checkedAt", checkedAt)
        val rel = JsonObject()
        for ((repo, release) in releases) {
            val o = JsonObject()
            o.addProperty("version", release.version)
            o.addProperty("url", release.url)
            o.addProperty("name", release.name)
            rel.add(repo, o)
        }
        root.add("releases", rel)
        val dis = JsonObject()
        for ((modId, version) in dismissed) dis.addProperty(modId, version)
        root.add("dismissed", dis)
        return Json.compact.toJson(root)
    }

    companion object {
        fun load(file: Path): UpdateCache {
            val empty = UpdateCache(file)
            val text = try {
                if (!Files.isRegularFile(file)) return empty
                Files.readString(file, StandardCharsets.UTF_8)
            } catch (e: Exception) {
                return empty
            }
            val parsed = try {
                JsonParser.parseString(text)
            } catch (e: Exception) {
                return empty
            }
            if (parsed == null || !parsed.isJsonObject) return empty
            val root = parsed.asJsonObject
            return try {
                val cache = UpdateCache(file)
                root.get("enabled")?.let { el ->
                    if (!el.isJsonPrimitive || !el.asJsonPrimitive.isBoolean) return empty
                    cache.enabled = el.asBoolean
                }
                root.get("checkedAt")?.let { el ->
                    if (!el.isJsonPrimitive || !el.asJsonPrimitive.isNumber) return empty
                    cache.checkedAt = el.asLong
                }
                root.get("releases")?.let { el ->
                    if (!el.isJsonObject) return empty
                    for ((repo, v) in el.asJsonObject.entrySet()) {
                        if (repo.isEmpty() || !v.isJsonObject) continue
                        val o = v.asJsonObject
                        val version = o.str("version") ?: continue
                        val url = o.str("url") ?: continue
                        val name = o.str("name") ?: continue
                        cache.releases[repo] = UpdateChecker.Release(version, url, name)
                    }
                }
                root.get("dismissed")?.let { el ->
                    if (!el.isJsonObject) return empty
                    for ((modId, v) in el.asJsonObject.entrySet()) {
                        if (modId.isEmpty() || !v.isJsonPrimitive || !v.asJsonPrimitive.isString) continue
                        cache.dismissed[modId] = v.asString
                    }
                }
                cache
            } catch (e: Exception) {
                empty
            }
        }
    }
}
