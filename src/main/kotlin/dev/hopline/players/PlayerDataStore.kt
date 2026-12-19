package dev.hopline.players

/** Small per-world files about players (identities, skins). Hopline alone: a folder in the world;
 *  PermaLAN: the world's cloud folder. Paths are relative ("identities.json", "skins/<sha>.png"). */
interface PlayerDataStore {
    class Versioned(val bytes: ByteArray, val etag: String)
    sealed class Write { data class Ok(val etag: String) : Write(); data class Conflict(val currentEtag: String?) : Write() }
    data class Entry(val path: String, val size: Long)
    fun readSmall(path: String): Versioned?
    /** expectedEtag == null: create only if absent. */
    fun writeIfMatch(path: String, bytes: ByteArray, expectedEtag: String?): Write
    fun upload(path: String, file: java.nio.file.Path)
    fun readRange(path: String, offset: Long, length: Int): ByteArray
    /** Files under [prefix] (a folder path like "skins/"), with paths relative to the store root. */
    fun list(prefix: String): List<Entry>
}
