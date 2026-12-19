package dev.hopline.players

import dev.hopline.util.Hashing
import java.io.RandomAccessFile
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.UUID

/**
 * [PlayerDataStore] backed by a local folder. The etag is the lowercase hex SHA-256 of the content,
 * so a conditional write is a compare-and-swap on the bytes.
 */
internal class LocalPlayerDataStore(root: Path) : PlayerDataStore {
    private val root: Path = root.toAbsolutePath().normalize()

    init {
        Files.createDirectories(this.root)
    }

    override fun readSmall(path: String): PlayerDataStore.Versioned? {
        val file = resolve(path)
        if (!Files.isRegularFile(file)) return null
        val bytes = Files.readAllBytes(file)
        return PlayerDataStore.Versioned(bytes, Hashing.sha256Hex(bytes))
    }

    @Synchronized
    override fun writeIfMatch(path: String, bytes: ByteArray, expectedEtag: String?): PlayerDataStore.Write {
        val target = resolve(path)
        val currentEtag = if (Files.isRegularFile(target)) Hashing.sha256Hex(Files.readAllBytes(target)) else null
        if (currentEtag != expectedEtag) return PlayerDataStore.Write.Conflict(currentEtag)
        writeAtomic(target, bytes)
        return PlayerDataStore.Write.Ok(Hashing.sha256Hex(bytes))
    }

    @Synchronized
    override fun upload(path: String, file: Path) {
        val target = resolve(path)
        Files.createDirectories(target.parent)
        val tmp = target.parent.resolve(TMP_PREFIX + UUID.randomUUID())
        try {
            Files.copy(file, tmp, StandardCopyOption.REPLACE_EXISTING)
            moveAtomic(tmp, target)
        } finally {
            Files.deleteIfExists(tmp)
        }
    }

    override fun readRange(path: String, offset: Long, length: Int): ByteArray {
        val file = resolve(path)
        RandomAccessFile(file.toFile(), "r").use { raf ->
            val size = raf.length()
            if (length <= 0 || offset >= size) return ByteArray(0)
            val start = offset.coerceAtLeast(0L)
            val len = minOf(length.toLong(), size - start).toInt()
            val out = ByteArray(len)
            raf.seek(start)
            raf.readFully(out)
            return out
        }
    }

    @Synchronized
    override fun list(prefix: String): List<PlayerDataStore.Entry> {
        if (!Files.exists(root)) return emptyList()
        val out = ArrayList<PlayerDataStore.Entry>()
        Files.walk(root).use { stream ->
            stream.filter { Files.isRegularFile(it) }.forEach { f ->
                if (f.fileName.toString().startsWith(TMP_PREFIX)) return@forEach
                val rel = root.relativize(f).joinToString("/") { it.toString() }
                if (rel.startsWith(prefix)) {
                    out.add(PlayerDataStore.Entry(rel, Files.size(f)))
                }
            }
        }
        out.sortBy { it.path }
        return out
    }

    private fun resolve(path: String): Path {
        val p = root.resolve(path).normalize()
        require(p.startsWith(root)) { "path escapes root: $path" }
        return p
    }

    private fun writeAtomic(target: Path, bytes: ByteArray) {
        Files.createDirectories(target.parent)
        val tmp = target.parent.resolve(TMP_PREFIX + UUID.randomUUID())
        try {
            Files.write(tmp, bytes)
            moveAtomic(tmp, target)
        } finally {
            Files.deleteIfExists(tmp)
        }
    }

    private fun moveAtomic(tmp: Path, target: Path) {
        try {
            Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private companion object {
        const val TMP_PREFIX = ".tmp-"
    }
}
