package dev.hopline.client

import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap

/** Remembers presence results for a short time so a server list does not probe on every redraw. */
internal class PresenceCache(
    private val ttlMs: Long = 30_000,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private class Entry(val future: CompletableFuture<PresenceResult>, @Volatile var doneAt: Long = 0L)

    private val entries = ConcurrentHashMap<String, Entry>()

    /** Cached result if younger than ttl; else runs [probe] (one in flight per key; others wait for it). */
    fun get(key: String, probe: () -> PresenceResult): PresenceResult {
        var mine: Entry? = null
        val entry = entries.compute(key) { _, old ->
            if (old != null && (old.doneAt == 0L || now() - old.doneAt < ttlMs)) {
                old
            } else {
                Entry(CompletableFuture()).also { mine = it }
            }
        }!!
        val owner = mine
        if (owner != null) {
            trim()
            try {
                val result = try {
                    probe()
                } catch (_: Exception) {
                    PresenceResult.Offline
                }
                owner.doneAt = now()
                owner.future.complete(result)
            } finally {
                if (!owner.future.isDone) {
                    owner.doneAt = now()
                    owner.future.complete(PresenceResult.Offline)
                }
            }
        }
        return try {
            entry.future.get()
        } catch (_: Exception) {
            PresenceResult.Offline
        }
    }

    private fun trim() {
        if (entries.size <= MAX_ENTRIES) return
        entries.entries
            .filter { it.value.doneAt != 0L }
            .sortedBy { it.value.doneAt }
            .take(entries.size - MAX_ENTRIES)
            .forEach { entries.remove(it.key, it.value) }
    }

    private companion object {
        const val MAX_ENTRIES = 64
    }
}
