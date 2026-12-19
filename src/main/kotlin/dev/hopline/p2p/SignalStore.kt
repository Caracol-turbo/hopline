package dev.hopline.p2p

/**
 * A shared folder both sides can read and write (PermaLAN: the world's cloud storage), used as a slow
 * but reliable extra signaling channel next to the relay and ntfy. Hopline alone has none: pass null.
 * Paths are `worlds/<roomId>/p2p/<clientId>.json` (see [P2pSignal.requestPath]).
 */
interface SignalStore {
    data class Entry(val path: String, val etag: String)

    class Blob(val bytes: ByteArray, val etag: String)

    /** Backend id; "gscript" (Google Apps Script) is slow and gets longer waits. */
    val id: String

    /** The store's clock, shared by host and guest, used to drop stale requests. */
    fun serverTimeMillis(): Long

    fun listQuick(prefix: String): List<Entry>

    /** The file and its etag, or null when it is absent (or not readable yet). */
    fun readSmall(path: String): Blob?

    /** Writes [bytes] only if [path] does not exist yet; false when it already exists. */
    fun createIfAbsent(path: String, bytes: ByteArray): Boolean

    /** No error if absent. */
    fun delete(path: String)
}
