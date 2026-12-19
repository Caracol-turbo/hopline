package dev.hopline.auth

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import dev.hopline.Hopline
import net.minecraft.client.Minecraft
import java.nio.charset.StandardCharsets
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.Base64

/**
 * Local store of the per-player auth seeds for one hosted world:
 * `{ "<lower name>": "<base64 seed>" }`. Never log its contents.
 */
internal class KeyStore(private val file: Path) {

    fun get(name: String): ByteArray? = synchronized(LOCK) {
        try {
            val encoded = readAll()[key(name)]?.asString ?: return null
            Base64.getDecoder().decode(encoded)
        } catch (t: Throwable) {
            Hopline.LOG.warn("Failed to read auth key store entry: {}", t.message)
            null
        }
    }

    fun put(name: String, seed: ByteArray) {
        write { obj -> obj.addProperty(key(name), Base64.getEncoder().encodeToString(seed)) }
    }

    fun remove(name: String) {
        write { obj -> obj.remove(key(name)) }
    }

    private fun key(name: String): String = name.lowercase()

    private fun readAll(): JsonObject {
        val text = try {
            Files.readString(file, StandardCharsets.UTF_8)
        } catch (e: NoSuchFileException) {
            return JsonObject()
        }
        return try {
            val element = JsonParser.parseString(text)
            if (element.isJsonObject) element.asJsonObject else JsonObject()
        } catch (t: Throwable) {
            Hopline.LOG.warn("Auth key store is corrupt, starting a new one: {}", t.message)
            JsonObject()
        }
    }

    // Callers on the auth worker and the client thread share the same file and its .tmp sibling.
    private fun write(edit: (JsonObject) -> Unit) = synchronized(LOCK) {
        try {
            val obj = readAll()
            edit(obj)
            writeAtomic(file, obj.toString().toByteArray(StandardCharsets.UTF_8))
        } catch (t: Throwable) {
            Hopline.LOG.warn("Failed to write auth key store: {}", t.message)
        }
    }

    companion object {
        /** One lock for every store: instances are created per call, all under the same keys folder. */
        private val LOCK = Any()

        fun forWorld(worldKey: String): KeyStore {
            val gameDir = Minecraft.getInstance().gameDirectory.toPath()
            val file = gameDir.resolve("hopline").resolve("keys").resolve("$worldKey.json")
            val legacy = gameDir.resolve("permalan").resolve("keys").resolve("$worldKey.json")
            synchronized(LOCK) {
                try {
                    if (!Files.exists(file) && Files.isRegularFile(legacy)) {
                        writeAtomic(file, Files.readAllBytes(legacy))
                        Hopline.LOG.info("migrated password keys for {}", worldKey)
                    }
                } catch (t: Throwable) {
                    Hopline.LOG.warn("Failed to migrate auth key store: {}", t.message)
                }
            }
            return KeyStore(file)
        }

        private fun writeAtomic(file: Path, bytes: ByteArray) {
            val target = file.toAbsolutePath()
            Files.createDirectories(target.parent)
            val tmp = Files.createTempFile(target.parent, target.fileName.toString(), ".tmp")
            try {
                Files.write(tmp, bytes)
                try {
                    Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                } catch (_: AtomicMoveNotSupportedException) {
                    Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING)
                }
            } finally {
                Files.deleteIfExists(tmp)
            }
        }
    }
}
