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

        /**
         * Copies every saved password file that PermaLAN 1.2.x kept in
         * `<gameDir>/permalan/keys/` (each `*.json` file) into `<gameDir>/hopline/keys/`,
         * skipping files that are already there: the originals stay and nothing is overwritten.
         * Returns how many files were copied. Call it once per launch.
         */
        fun migrateLegacy(gameDir: Path): Int {
            val legacyDir = gameDir.resolve("permalan").resolve("keys")
            val targetDir = gameDir.resolve("hopline").resolve("keys")
            if (!Files.isDirectory(legacyDir)) return 0
            var copied = 0
            synchronized(LOCK) {
                val entries = try {
                    Files.newDirectoryStream(legacyDir, "*.json").use { it.toList() }
                } catch (t: Throwable) {
                    Hopline.LOG.warn("Failed to read legacy auth key store: {}", t.message)
                    return 0
                }
                for (legacy in entries) {
                    val name = legacy.fileName?.toString() ?: continue
                    if (!isPlainFileName(name) || !Files.isRegularFile(legacy)) continue
                    val target = targetDir.resolve(name)
                    try {
                        if (Files.exists(target)) continue
                        writeAtomic(target, Files.readAllBytes(legacy))
                        copied++
                    } catch (t: Throwable) {
                        Hopline.LOG.warn("Failed to migrate auth key store file {}: {}", name, t.message)
                    }
                }
            }
            if (copied > 0) {
                Hopline.LOG.info("Hopline: migrated {} saved password file(s) from PermaLAN 1.2", copied)
            }
            return copied
        }

        private fun isPlainFileName(name: String): Boolean =
            name.isNotEmpty() && name != "." && name != ".." &&
                name.indexOf('/') < 0 && name.indexOf('\\') < 0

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
