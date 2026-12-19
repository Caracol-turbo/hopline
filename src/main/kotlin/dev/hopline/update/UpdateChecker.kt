package dev.hopline.update

import dev.hopline.HookRegistration
import dev.hopline.Hopline
import net.minecraft.client.Minecraft
import java.net.http.HttpClient
import java.nio.file.Path
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList

internal const val UPDATE_DAY_MILLIS: Long = 24L * 60L * 60L * 1000L
internal const val UPDATE_LOG_DISABLED = "Hopline: update check skipped (disabled)"
internal const val UPDATE_LOG_CACHED = "Hopline: update check skipped (cached)"
internal const val UPDATE_LOG_OFFLINE = "Hopline: update check skipped (offline-or-failed)"
internal fun updateLogCount(count: Int): String = "Hopline: update check: $count update(s)"

/**
 * Public update checker: asks GitHub Releases whether a newer version of Hopline (or another mod
 * built on Hopline) exists. The answer is cached for a day; nothing but the request is sent.
 */
object UpdateChecker {
    data class Release(val version: String, val url: String, val name: String)

    data class Update(
        val modId: String,
        val displayName: String,
        val installed: String,
        val release: Release,
        val modrinthUrl: String,
    )

    /** System property with the GitHub API base; default `https://api.github.com`. */
    const val API_BASE_PROPERTY = "hopline.updateCheck.apiBase"

    /** System property that disables the check when it is `"false"`. */
    const val ENABLED_PROPERTY = "hopline.updateCheck"

    private const val DEFAULT_API_BASE = "https://api.github.com"

    internal data class Project(val modId: String, val displayName: String, val repo: String, val modrinthSlug: String)

    private data class RunInput(
        val work: UpdateCache,
        val projects: List<Project>,
        val propertyEnabled: Boolean,
        val hoplineVersion: String,
    )

    private val projects = CopyOnWriteArrayList<Project>()
    private val listeners = CopyOnWriteArrayList<() -> Unit>()
    private val lock = Any()
    @Volatile
    private var cache: UpdateCache? = null
    @Volatile
    private var cacheFile: Path? = null
    @Volatile
    private var updates: List<Update> = emptyList()
    private var started = false

    private val httpClient: HttpClient by lazy {
        HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build()
    }

    /** A mod built on Hopline registers its GitHub repo ("Owner/name") and Modrinth slug. Call during mod init. */
    @JvmStatic
    fun register(modId: String, displayName: String, repo: String, modrinthSlug: String) {
        synchronized(lock) {
            projects.removeIf { it.modId == modId }
            projects.add(Project(modId, displayName, repo, modrinthSlug))
        }
    }

    /** Starts the check once per launch, on a daemon thread; never blocks. Called by Hopline on the first client tick. */
    @JvmStatic
    fun startOnce(cacheFile: Path, installed: (String) -> String?) {
        synchronized(lock) {
            if (started) return
            started = true
            this.cacheFile = cacheFile
            this.cache = UpdateCache.load(cacheFile)
        }
        val thread = Thread({ runCheck(cacheFile, installed) }, "Hopline update check")
        thread.isDaemon = true
        thread.start()
    }

    /** Newer releases found, minus dismissed versions. Empty while checking, when disabled, offline, or nothing is newer. */
    @JvmStatic
    fun available(): List<Update> {
        if (!isEnabled()) return emptyList()
        return updates
    }

    @JvmStatic
    fun availableFor(modId: String): Update? = available().firstOrNull { it.modId == modId }

    @JvmStatic
    fun dismiss(modId: String, version: String) {
        synchronized(lock) {
            val c = cache ?: UpdateCache.load(cacheFile ?: return).also { cache = it }
            c.dismissed[modId] = version
            saveQuietly(c)
            updates = updates.filterNot { it.modId == modId && it.release.version == version }
        }
        notifyListeners()
    }

    /** True unless disabled by the system property or by the persisted setting. */
    @JvmStatic
    fun isEnabled(): Boolean {
        if (!isEnabledByProperty()) return false
        val c = cache ?: return true
        return c.enabled
    }

    /** Persisted; when re-enabled, a check may run on next launch. */
    @JvmStatic
    fun setEnabled(enabled: Boolean) {
        synchronized(lock) {
            val c = cache ?: UpdateCache.load(cacheFile ?: return).also { cache = it }
            if (c.enabled == enabled) return
            c.enabled = enabled
            saveQuietly(c)
            if (!enabled) updates = emptyList()
        }
        notifyListeners()
    }

    /** Called on the client thread when results change (e.g. to refresh an open screen). */
    @JvmStatic
    fun addListener(listener: () -> Unit): HookRegistration {
        listeners.add(listener)
        return HookRegistration { listeners.remove(listener) }
    }

    private fun isEnabledByProperty(): Boolean = System.getProperty(ENABLED_PROPERTY) != "false"

    private fun isEnabledLocked(c: UpdateCache): Boolean = isEnabledByProperty() && c.enabled

    private fun saveQuietly(c: UpdateCache) {
        try {
            c.save()
        } catch (e: Exception) {
            Hopline.LOG.warn("Hopline: could not save update cache: {}", e.message)
        }
    }

    private fun apiBase(): String =
        System.getProperty(API_BASE_PROPERTY)?.trim()?.takeIf { it.isNotEmpty() } ?: DEFAULT_API_BASE

    private fun safeInstalled(installed: (String) -> String?, modId: String): String? =
        try {
            installed(modId)
        } catch (e: Exception) {
            null
        }

    private fun runCheck(file: Path, installed: (String) -> String?) {
        try {
            val input = synchronized(lock) {
                val c = cache ?: UpdateCache.load(file).also { cache = it }
                cacheFile = file
                RunInput(
                    work = c.copy(),
                    projects = projects.toList(),
                    propertyEnabled = isEnabledByProperty(),
                    hoplineVersion = safeInstalled(installed, "hopline") ?: "unknown",
                )
            }
            val engine = UpdateEngine(
                http = httpClient,
                apiBase = apiBase(),
                timeout = GitHubReleases.DEFAULT_TIMEOUT,
                now = { System.currentTimeMillis() },
                installed = installed,
            )
            val result = engine.run(input.work, input.projects, input.propertyEnabled, input.hoplineVersion)
            var logLine = result.logLine
            synchronized(lock) {
                val c = cache ?: input.work
                if (result.attempted) {
                    c.releases.clear()
                    c.releases.putAll(input.work.releases)
                    c.checkedAt = input.work.checkedAt
                    saveQuietly(c)
                }
                val finalUpdates = when {
                    !isEnabledLocked(c) || result.offline -> emptyList()
                    else -> computeUpdates(c, input.projects, installed)
                }
                updates = finalUpdates
                if (result.attempted) {
                    logLine = if (result.offline) UPDATE_LOG_OFFLINE else updateLogCount(finalUpdates.size)
                }
            }
            Hopline.LOG.info(logLine)
            notifyListeners()
        } catch (e: Throwable) {
            Hopline.LOG.info(UPDATE_LOG_OFFLINE)
        }
    }

    private fun notifyListeners() {
        val snapshot = listeners.toList()
        if (snapshot.isEmpty()) return
        val task = Runnable {
            for (listener in snapshot) {
                try {
                    listener()
                } catch (e: Throwable) {
                    Hopline.LOG.warn("Hopline: update listener failed: {}", e.toString())
                }
            }
        }
        try {
            Minecraft.getInstance().execute(task)
        } catch (e: Throwable) {
            task.run()
        }
    }
}

/** Newer releases minus dismissed versions, in registration order. */
internal fun computeUpdates(
    cache: UpdateCache,
    projects: List<UpdateChecker.Project>,
    installed: (String) -> String?,
): List<UpdateChecker.Update> {
    val out = ArrayList<UpdateChecker.Update>()
    for (p in projects) {
        val release = cache.releases[p.repo] ?: continue
        if (cache.dismissed[p.modId] == release.version) continue
        val have = try {
            installed(p.modId)
        } catch (e: Exception) {
            null
        } ?: continue
        if (!Versions.isNewer(release.version, have)) continue
        out.add(
            UpdateChecker.Update(
                modId = p.modId,
                displayName = p.displayName,
                installed = have,
                release = release,
                modrinthUrl = "https://modrinth.com/mod/${p.modrinthSlug}",
            ),
        )
    }
    return out
}

/**
 * Testable core of the check (no Minecraft): honours the 24 h cache, fetches every registered
 * repo, keeps the previous cached release when a fetch fails, and filters dismissed versions.
 */
internal class UpdateEngine(
    private val http: HttpClient,
    private val apiBase: String,
    private val timeout: Duration,
    private val now: () -> Long,
    private val installed: (String) -> String?,
) {
    data class Result(
        val updates: List<UpdateChecker.Update>,
        val logLine: String,
        /** True when a fetch phase ran (the cache was stale and the check was enabled). */
        val attempted: Boolean,
        /** True when a fetch phase ran and no repo answered. */
        val offline: Boolean,
    )

    fun run(
        cache: UpdateCache,
        projects: List<UpdateChecker.Project>,
        propertyEnabled: Boolean,
        hoplineVersion: String,
    ): Result {
        if (!propertyEnabled || !cache.enabled) {
            return Result(emptyList(), UPDATE_LOG_DISABLED, attempted = false, offline = false)
        }
        val t = now()
        if (cache.checkedAt > 0L && t >= cache.checkedAt && t - cache.checkedAt < UPDATE_DAY_MILLIS) {
            return Result(computeUpdates(cache, projects, installed), UPDATE_LOG_CACHED, attempted = false, offline = false)
        }
        var answered = 0
        for (p in projects) {
            val release = GitHubReleases.fetchLatest(http, apiBase, p.repo, hoplineVersion, timeout)
            if (release != null) {
                cache.releases[p.repo] = release
                answered++
            }
        }
        cache.checkedAt = now()
        val offline = projects.isNotEmpty() && answered == 0
        val updates = if (offline) emptyList() else computeUpdates(cache, projects, installed)
        val logLine = if (offline) UPDATE_LOG_OFFLINE else updateLogCount(updates.size)
        return Result(updates, logLine, attempted = true, offline = offline)
    }
}
