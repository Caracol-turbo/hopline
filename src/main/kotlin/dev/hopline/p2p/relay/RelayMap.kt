package dev.hopline.p2p.relay

import dev.hopline.Hopline
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.TimeZone
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

/**
 * The relays Hopline may use and the choice of a "home" relay (the closest one).
 *
 * Built in are n0's four public relays for iroh (https://www.iroh.computer; free, without an
 * account, for development and hobby use, rate limited and without an uptime guarantee) and
 * PermaLAN's own relay on Heroku (US, always on), which requires an access token that is built
 * into Hopline. Hopline uses the relays mainly to exchange connection details, and for game
 * traffic only when no direct path works. The list can be replaced (system property
 * `hopline.relays`, comma-separated URLs) with a self-hosted iroh-relay or a paid one; an
 * optional token (`hopline.relay.token`) is sent as `Authorization: Bearer` to the relays listed
 * there. Each relay gets only its own token (see [tokenFor]): a token is never sent to another
 * host.
 */
object RelayMap {
    const val HEROKU_TOKEN = "hrl_5QxRMgm__lQjBtem1qO1ZNksFlki5SKi"
    /** Public access token of PermaLAN's EU relay (Heroku Europe), same policy as [HEROKU_TOKEN]. */
    const val HEROKU_EU_TOKEN = "hrl_2HDNLTBcwO6fQXMRXKnYN0rHjg-ZnmwW"

    /** Why [chooseDetailed] picked a relay: preferred own relay, fastest of all, or no reply at all. */
    enum class PickReason { PREFERRED, FASTEST, NO_REPLY }

    /** A home-relay choice: the relay URL, its measured latency in milliseconds (null if none answered) and why it was picked. */
    data class RelayPick(val url: String, val latencyMs: Long?, val reason: PickReason)

    /** How much slower than the fastest relay our own relay may be and still be preferred. */
    const val OWN_RELAY_MAX_EXTRA_MS = 150L

    /** Our own relay is preferred at or below this latency, even when n0's is faster. */
    const val OWN_RELAY_MAX_MS = 600L

    /** The last home relay chosen by [pickHome], for status screens; null before the first pick. */
    @Volatile
    var lastPick: RelayPick? = null
        private set

    /** Latencies measured by the last [pickHome], in milliseconds (`null` = no reply); empty before the first. */
    @Volatile
    var lastLatencies: Map<String, Long?> = emptyMap()
        private set

    /**
     * True when the last [pickHome] did not choose one of our own relays because none of them answered,
     * while they are in the map: typical of a probe sent while the network was still waking up.
     */
    fun ownRelayUnanswered(): Boolean {
        val pick = lastPick ?: return false
        if (pick.reason == PickReason.PREFERRED) return false
        val own = lastLatencies.filterKeys { isOwnRelay(it) }
        return own.isNotEmpty() && own.values.all { it == null }
    }

    /** One relay and what it needs: its URL, region ("eu", "us", "ap" or null) and optional access token. */
    data class RelayEntry(val url: String, val region: String?, val token: String? = null)

    val N0_PUBLIC_RELAYS: List<String> = listOf(
        "https://euc1-1.relay.n0.iroh.link",
        "https://use1-1.relay.n0.iroh.link",
        "https://usw1-1.relay.n0.iroh.link",
        "https://aps1-1.relay.n0.iroh.link",
    )

    /** The relays used when `hopline.relays` is not set: n0's public relays plus PermaLAN's Heroku relay. */
    val BUILTIN_RELAYS: List<RelayEntry> = listOf(
        RelayEntry("https://euc1-1.relay.n0.iroh.link", "eu"),
        RelayEntry("https://use1-1.relay.n0.iroh.link", "us"),
        RelayEntry("https://usw1-1.relay.n0.iroh.link", "us"),
        RelayEntry("https://aps1-1.relay.n0.iroh.link", "ap"),
        RelayEntry("https://permalan-relay-eu-e2d78ce41923.herokuapp.com", "eu", HEROKU_EU_TOKEN),
        RelayEntry("https://permalan-relay-us-dc67cf0360c9.herokuapp.com", "us", HEROKU_TOKEN),
    )

    private const val RELAYS_PROPERTY = "hopline.relays"
    private const val TOKEN_PROPERTY = "hopline.relay.token"
    private const val RATE_PROPERTY = "hopline.relay.rateKBps"
    private const val PROBE_TIMEOUT_MILLIS = 3_000L
    private const val PROBE_ROUNDS = 4
    private const val TIE_MIN_MILLIS = 15.0
    private const val TIE_FRACTION = 0.15
    private const val UNHEALTHY_MILLIS = 30 * 60 * 1000L

    /** Relay origin -> time (millis) until which it is skipped, because it rejected our token. */
    private val unhealthyUntil = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /**
     * Skips [relayUrl] for [UNHEALTHY_MILLIS] (e.g. its access token was rejected). Keyed by
     * origin, so its path or scheme variant does not matter.
     */
    fun markUnhealthy(relayUrl: String, reason: String) {
        val key = origin(relayUrl) ?: relayUrl.trim()
        unhealthyUntil[key] = System.currentTimeMillis() + UNHEALTHY_MILLIS
        Hopline.LOG.info("Relay {} marked unhealthy for {} min: {}", hostOf(relayUrl), UNHEALTHY_MILLIS / 60_000, reason)
    }

    private fun isUnhealthy(relayUrl: String, now: Long = System.currentTimeMillis()): Boolean {
        val key = origin(relayUrl) ?: relayUrl.trim()
        val until = unhealthyUntil[key] ?: return false
        if (until > now) return true
        unhealthyUntil.remove(key, until)
        return false
    }

    private fun hostOf(relayUrl: String): String =
        runCatching { URI(relayUrl.trim()).host }.getOrNull() ?: relayUrl

    /** Relay pacing: token-bucket rate and burst, KCP send window, inbound queue limit and lowest back-off factor. */
    data class RelayPacing(
        val bytesPerSec: Int,
        val burstBytes: Int,
        val sendWindow: Int,
        val inboundBytes: Long,
        val minFactor: Double,
    )

    /** Pacing for n0's public relays: tuned for their ~128 KB/s rate limit. */
    val N0_PACING = RelayPacing(100 * 1024, 24 * 1024, 16, 8L * 1024, 0.75)

    /** Pacing for our own relays (no rate limit): fast start, backing off on congestion. */
    val FAST_PACING = RelayPacing(1536 * 1024, 192 * 1024, 128, 64L * 1024, 96.0 / 1536.0)

    private fun hostOrNull(relayUrl: String?): String? =
        relayUrl?.let { url -> runCatching { URI(url.trim()).host }.getOrNull() }?.ifEmpty { null }

    private fun isN0Host(host: String): Boolean = host.lowercase().endsWith(".relay.n0.iroh.link")

    /** True for relays that are not n0's public ones (the built-in Heroku relay, anything in hopline.relays). */
    fun isOwnRelay(url: String): Boolean {
        val host = hostOrNull(url) ?: return false
        return !isN0Host(host)
    }

    /** n0's public relays (and an unknown relay) get [N0_PACING]; any other relay [FAST_PACING]. */
    fun pacingFor(relayUrl: String?): RelayPacing {
        val kb = System.getProperty(RATE_PROPERTY)?.trim()?.toIntOrNull()
        if (kb != null && kb > 0) {
            val bytesPerSec = kb * 1024
            return RelayPacing(
                bytesPerSec = bytesPerSec,
                burstBytes = maxOf(16 * 1024, bytesPerSec / 8),
                sendWindow = (bytesPerSec / (12 * 1024)).coerceIn(16, 256),
                inboundBytes = maxOf(8 * 1024, bytesPerSec / 24).toLong(),
                minFactor = minOf(0.75, 96.0 * 1024 / bytesPerSec),
            )
        }
        val host = hostOrNull(relayUrl) ?: return N0_PACING
        return if (isN0Host(host)) N0_PACING else FAST_PACING
    }

    /** A short region code for n0's relays ("euc1"), or the relay's host name for any other relay. */
    fun regionOf(relayUrl: String): String {
        val host = runCatching { URI.create(relayUrl.trim()).host }.getOrNull() ?: relayUrl
        return if (host.endsWith(".relay.n0.iroh.link")) host.substringBefore('-') else host
    }

    /** The configured list when `hopline.relays` is set, or null. Empty list means "relay off". */
    private fun configuredRelays(): List<String>? {
        val configured = System.getProperty(RELAYS_PROPERTY) ?: return null
        return configured.split(',').map { it.trim() }.filter { it.isNotEmpty() && it != "off" }
    }

    /** The relays to use: the configured list, or the built-in relays. Empty means "relay off". */
    fun relays(): List<String> = configuredRelays() ?: BUILTIN_RELAYS.map { it.url }

    private fun configuredToken(): String? = System.getProperty(TOKEN_PROPERTY)?.trim()?.ifEmpty { null }

    /**
     * The access token to send to [relayUrl], or null when none should be sent.
     *
     * With `hopline.relays` set, `hopline.relay.token` goes only to relays whose origin matches an
     * entry of that list, and a built-in relay keeps its built-in token (when the property is not
     * set). Without it, a built-in relay gets its built-in token and any other host gets null.
     */
    fun tokenFor(relayUrl: String): String? {
        val target = origin(relayUrl) ?: return null
        val builtinToken = BUILTIN_RELAYS.firstOrNull { origin(it.url) == target }?.token
        val configured = configuredRelays() ?: return builtinToken
        val configuredOrigins = configured.mapNotNull { origin(it) }.toSet()
        if (target in configuredOrigins) return configuredToken() ?: builtinToken
        return builtinToken
    }

    /** Scheme (wss≡https, ws≡http), host and effective port; lowercased, path and trailing slash ignored. */
    private fun origin(url: String): String? {
        val uri = runCatching { URI(url.trim()) }.getOrNull() ?: return null
        val rawScheme = uri.scheme?.lowercase() ?: return null
        val scheme = when (rawScheme) {
            "wss", "https" -> "https"
            "ws", "http" -> "http"
            else -> return null
        }
        val host = uri.host?.lowercase() ?: return null
        val port = if (uri.port > 0) uri.port else if (scheme == "https") 443 else 80
        return "$scheme://$host:$port"
    }

    /**
     * The relay to use as "home": every relay is probed at once (four `GET /ping` on one keep-alive
     * connection, the first warming it up, so DNS/TCP/TLS do not skew the comparison) and the one
     * with the lowest latency wins, with the PC's timezone breaking near-ties (see [choose]).
     * Relays marked unhealthy (see [markUnhealthy]) are not probed, unless all are. The first
     * relay of the probed list when none answers. Null when the relay is turned off.
     */
    fun pickHome(relays: List<String> = relays(), http: HttpClient = probeClient): String? {
        if (relays.isEmpty()) return null
        val now = System.currentTimeMillis()
        val healthy = relays.filterNot { isUnhealthy(it, now) }
        val skipped = relays.filter { it !in healthy }
        val toProbe = when {
            healthy.isEmpty() -> {
                if (relays.isNotEmpty()) Hopline.LOG.info("All relays are marked unhealthy; probing all anyway")
                relays
            }
            skipped.isNotEmpty() -> {
                Hopline.LOG.info(
                    "Skipping unhealthy relay(s): {}",
                    skipped.joinToString(", ") { regionOf(it) },
                )
                healthy
            }
            else -> healthy
        }
        val probes = LinkedHashMap<String, CompletableFuture<Long?>>()
        for (url in toProbe) probes[url] = probeRelay(http, url)
        CompletableFuture.allOf(*probes.values.toTypedArray())
            .completeOnTimeout(null, PROBE_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS)
            .join()
        val latencies = LinkedHashMap<String, Long?>()
        for ((url, probe) in probes) latencies[url] = runCatching { probe.getNow(null) }.getOrNull()
        Hopline.LOG.info(
            "Relay latency: {}",
            latencies.entries.joinToString(", ") { (url, ms) ->
                val name = regionOf(url)
                if (ms != null) "$name $ms ms" else "$name no reply"
            },
        )
        val pick = chooseDetailed(latencies, TimeZone.getDefault().id) ?: RelayPick(toProbe.first(), null, PickReason.NO_REPLY)
        lastLatencies = latencies
        lastPick = pick
        val home = pick.url
        if (pick.latencyMs == null) {
            Hopline.LOG.info("No relay answered the latency probe; using {} ({})", regionOf(home), pick.reason)
        } else {
            Hopline.LOG.info("Home relay: {} ({} ms, {})", regionOf(home), pick.latencyMs, pick.reason)
        }
        return home
    }

    /**
     * Picks the home relay from measured latencies, in milliseconds (`null` = no reply), and says why:
     * our own relays (see [isOwnRelay]) are preferred over n0's public ones when the best of ours
     * is at most [OWN_RELAY_MAX_MS], even if n0's is faster, or at most [OWN_RELAY_MAX_EXTRA_MS]
     * slower than the best of the rest; otherwise the fastest wins.
     * Within each group the fastest relay wins unless another relay is within max(15 ms, 15 %) of it
     * *and* lies in the region of [tz]: Europe and Africa timezones are "eu", America is "us", Asia,
     * Australia and Pacific are "ap"; n0's euc1 is "eu", use1/usw1 "us", aps1 "ap", the built-in
     * Heroku relay is "us", and other relays have no region. Relays with no reply are ignored; when
     * none answered, the first relay of the map is returned with [PickReason.NO_REPLY]. The keys can
     * be relay URLs or region names. Returns null only for an empty map.
     */
    fun choose(latencies: Map<String, Long?>, tz: String): String? = chooseDetailed(latencies, tz)?.url

    /**
     * Like [choose], but returns the relay, its latency and the [PickReason]; null only for an
     * empty map. When none answered, the first key is returned with a null latency and
     * [PickReason.NO_REPLY].
     */
    fun chooseDetailed(latencies: Map<String, Long?>, tz: String): RelayPick? {
        if (latencies.isEmpty()) return null
        val answered = latencies.entries.filter { it.value != null }
        if (answered.isEmpty()) return RelayPick(latencies.keys.first(), null, PickReason.NO_REPLY)
        val own = answered.filter { isOwnRelay(it.key) }
        val others = answered.filter { !isOwnRelay(it.key) }
        val bestOwn = pickWithTies(own, tz)
        val bestOther = pickWithTies(others, tz)
        if (bestOwn != null && (
                bestOther == null ||
                    bestOwn.value!! <= OWN_RELAY_MAX_MS ||
                    bestOwn.value!! - bestOther.value!! <= OWN_RELAY_MAX_EXTRA_MS
                )
        ) {
            return RelayPick(bestOwn.key, bestOwn.value, PickReason.PREFERRED)
        }
        return RelayPick(bestOther!!.key, bestOther.value, PickReason.FASTEST)
    }

    /** Fastest entry of [entries], with the timezone region of [tz] breaking near ties. Null when empty. */
    private fun pickWithTies(entries: List<Map.Entry<String, Long?>>, tz: String): Map.Entry<String, Long?>? {
        if (entries.isEmpty()) return null
        val sorted = entries.sortedBy { it.value }
        val fastest = sorted.first()
        val fastestMs = fastest.value!!
        val tieBand = maxOf(TIE_MIN_MILLIS, fastestMs * TIE_FRACTION)
        val contenders = sorted.filter { it.value!! - fastestMs <= tieBand }
        val region = timezoneRegion(tz)
        if (region != null) {
            contenders.firstOrNull { relayRegion(it.key) == region }?.let { return it }
        }
        return fastest
    }

    /**
     * Four `GET /ping` in a row on the same [HttpClient] (HTTP keep-alive): the first warms the
     * connection and only counts when it is the only success; the latency is the lowest of the
     * second, third and fourth replies. Null when none succeeded.
     */
    private fun probeRelay(http: HttpClient, relayUrl: String): CompletableFuture<Long?> {
        val request = HttpRequest.newBuilder(URI.create(pingUrl(relayUrl)))
            .timeout(Duration.ofMillis(PROBE_TIMEOUT_MILLIS))
            .GET()
            .build()
        var chain: CompletableFuture<List<Long?>> = CompletableFuture.completedFuture(emptyList())
        repeat(PROBE_ROUNDS) {
            chain = chain.thenCompose { rounds ->
                pingOnce(http, request).thenApply { ms -> rounds + ms }
            }
        }
        return chain.thenApply { rounds ->
            val measured = rounds.drop(1).filterNotNull()
            when {
                measured.isNotEmpty() -> measured.min()
                rounds.firstOrNull() != null -> rounds.first()
                else -> null
            }
        }
    }

    private fun pingOnce(http: HttpClient, request: HttpRequest): CompletableFuture<Long?> {
        val started = System.nanoTime()
        return http.sendAsync(request, HttpResponse.BodyHandlers.discarding())
            .thenApply<Long?> { response ->
                if (response.statusCode() in 200..299) (System.nanoTime() - started) / 1_000_000 else null
            }
            .exceptionally { null }
    }

    private fun timezoneRegion(tz: String): String? = when {
        tz.startsWith("Europe/") || tz.startsWith("Africa/") -> "eu"
        tz.startsWith("America/") -> "us"
        tz.startsWith("Asia/") || tz.startsWith("Australia/") || tz.startsWith("Pacific/") -> "ap"
        else -> null
    }

    private fun relayRegion(relay: String): String? {
        val target = origin(relay)
        if (target != null) {
            BUILTIN_RELAYS.firstOrNull { origin(it.url) == target }?.let { return it.region }
        }
        return when (regionOf(relay)) {
            "euc1" -> "eu"
            "use1", "usw1" -> "us"
            "aps1" -> "ap"
            else -> null
        }
    }

    private fun pingUrl(relayUrl: String): String {
        val uri = URI.create(relayUrl.trim())
        val scheme = if (uri.scheme == "http" || uri.scheme == "ws") "http" else "https"
        val port = if (uri.port > 0) ":${uri.port}" else ""
        return "$scheme://${uri.host}$port/ping"
    }

    private val probeClient: HttpClient by lazy {
        HttpClient.newBuilder().connectTimeout(Duration.ofMillis(PROBE_TIMEOUT_MILLIS)).build()
    }
}
