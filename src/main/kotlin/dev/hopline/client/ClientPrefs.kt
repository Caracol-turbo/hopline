package dev.hopline.client

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import dev.hopline.Hopline
import net.minecraft.client.Minecraft
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path

/** Small per-player Hopline settings: `<gameDir>/hopline/settings.json`. */
internal object ClientPrefs {
    private val lock = Any()
    private var cache: JsonObject? = null

    private fun file(): Path = Minecraft.getInstance().gameDirectory.toPath().resolve("hopline/settings.json")

    private fun load(): JsonObject = synchronized(lock) {
        cache ?: runCatching {
            val f = file()
            if (Files.isRegularFile(f)) JsonParser.parseString(Files.readString(f, StandardCharsets.UTF_8)).asJsonObject else JsonObject()
        }.getOrElse {
            Hopline.LOG.warn("Hopline settings unreadable, using defaults: {}", it.toString())
            JsonObject()
        }.also { cache = it }
    }

    private fun save(json: JsonObject) {
        runCatching {
            val f = file()
            Files.createDirectories(f.parent)
            Files.writeString(f, json.toString(), StandardCharsets.UTF_8)
        }.onFailure { Hopline.LOG.warn("Could not save Hopline settings: {}", it.toString()) }
    }

    /** Whether route [type]'s slow-relay advice may be shown ("Don't show again" turns it off). */
    fun hintEnabled(type: String): Boolean =
        load().getAsJsonObject(HINTS)?.get(type)?.takeIf { it.isJsonPrimitive }?.asBoolean ?: true

    fun setHintEnabled(type: String, enabled: Boolean) {
        val json = synchronized(lock) {
            val root = load()
            val hints = root.getAsJsonObject(HINTS) ?: JsonObject().also { root.add(HINTS, it) }
            hints.addProperty(type, enabled)
            root.deepCopy()
        }
        save(json)
    }

    private const val HINTS = "routeHints"
}
