package dev.hopline.p2p

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption

/** A [SignalStore] in a local folder, standing in for a shared cloud folder in tests. */
class FolderSignalStore(private val root: Path) : SignalStore {
    override val id: String = "folder"

    override fun serverTimeMillis(): Long = System.currentTimeMillis()

    private fun file(path: String): Path = root.resolve(path)

    override fun listQuick(prefix: String): List<SignalStore.Entry> {
        val dir = file(prefix)
        if (!Files.isDirectory(dir)) return emptyList()
        return Files.list(dir).use { s ->
            s.filter { Files.isRegularFile(it) }.map { p ->
                SignalStore.Entry(prefix + p.fileName.toString(), Files.getLastModifiedTime(p).toMillis().toString())
            }.toList()
        }
    }

    override fun readSmall(path: String): SignalStore.Blob? {
        val f = file(path)
        if (!Files.isRegularFile(f)) return null
        return SignalStore.Blob(Files.readAllBytes(f), Files.getLastModifiedTime(f).toMillis().toString())
    }

    @Synchronized
    override fun createIfAbsent(path: String, bytes: ByteArray): Boolean {
        val f = file(path)
        Files.createDirectories(f.parent)
        return try {
            Files.write(f, bytes, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)
            true
        } catch (_: java.nio.file.FileAlreadyExistsException) {
            false
        }
    }

    override fun delete(path: String) {
        Files.deleteIfExists(file(path))
    }
}
