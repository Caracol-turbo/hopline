package dev.hopline.client.status

import dev.hopline.HookRegistration
import dev.hopline.Hopline
import java.util.concurrent.CopyOnWriteArrayList

/** Registry of the mods that can host the shared world, asked by Hopline's status screen. */
object HostStatusSources {
    private val sources = CopyOnWriteArrayList<HostStatusSource>()

    /** Registers [source]; the newest registration is asked first. Closing the handle removes it. */
    @JvmStatic
    fun register(source: HostStatusSource): HookRegistration {
        sources.add(source)
        return HookRegistration { sources.remove(source) }
    }

    /** The newest registered source whose isActive() is true (a source that throws counts as inactive), or null. */
    @JvmStatic
    fun active(): HostStatusSource? {
        val snapshot = sources.toTypedArray()
        for (i in snapshot.indices.reversed()) {
            val source = snapshot[i]
            try {
                if (source.isActive()) return source
            } catch (e: Throwable) {
                Hopline.LOG.warn("Hopline hook failed: {}", e.toString())
            }
        }
        return null
    }
}

/** Registry of the sections shown by Hopline's status screen. */
object StatusSections {
    private val providers = CopyOnWriteArrayList<StatusSectionProvider>()
    private val lock = Any()

    /** Registers [provider]; re-registering the same id replaces the old one. Closing the handle removes it. */
    @JvmStatic
    fun register(provider: StatusSectionProvider): HookRegistration {
        synchronized(lock) {
            providers.removeIf { it.id == provider.id }
            providers.add(provider)
        }
        return HookRegistration {
            synchronized(lock) {
                providers.removeIf { it === provider }
            }
        }
    }

    /** Visible providers sorted by order, then by id; a provider whose visible() throws is skipped. */
    @JvmStatic
    fun visibleSorted(): List<StatusSectionProvider> {
        val snapshot = providers.toTypedArray()
        val visible = ArrayList<StatusSectionProvider>(snapshot.size)
        for (provider in snapshot) {
            try {
                if (provider.visible()) visible.add(provider)
            } catch (e: Throwable) {
                Hopline.LOG.warn("Hopline hook failed: {}", e.toString())
            }
        }
        return visible.sortedWith(compareBy<StatusSectionProvider> { it.order }.thenBy { it.id })
    }
}
