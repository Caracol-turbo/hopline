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
 * The relays PermaLAN may use and the choice of a "home" relay (the closest one).
 *
 * By default these are the public relays run by n0 for iroh (https://www.iroh.computer). n0 offers
 * them free, without an account, for development and hobby use, rate limited and without an
 * uptime guarantee. PermaLAN uses them mainly to exchange connection details, and for game traffic
 * only when no direct path works. The list can be replaced (system property
 * `hopline.relays`, comma-separated URLs) with a self-hosted iroh-relay or a paid one; an
 * optional token (`hopline.relay.token`) is sent as `Authorization: Bearer`.
 */
object RelayMap {
    val N0_PUBLIC_RELAYS: List<String> = listOf(
        "https://euc1-1.relay.n0.iroh.link",
        "https://use1-1.relay.n0.iroh.link",
        "https://usw1-1.relay.n0.iroh.link",
        "https://aps1-1.relay.n0.iroh.link",
    )

    private const val RELAYS_PROPERTY = "hopline.relays"
    private const val TOKEN_PROPERTY = "hopline.relay.token"
    private const val PROBE_TIMEOUT_MILLIS = 3_000L
    private const val PROBE_ROUNDS = 3
    private const val TIE_MIN_MILLIS = 15.0
    private const val TIE_FRACTION = 0.15

    /** A short region code for n0's relays ("euc1"), or the relay's host name for any other relay. */
    fun regionOf(relayUrl: String): String {
        val host = runCatching { URI.create(relayUrl.trim()).host }.getOrNull() ?: relayUrl
        return if (host.endsWith(".relay.n0.iroh.link")) host.substringBefore('-') else host
    }

    /** The relays to use: the configured list, or n0's public relays. Empty means "relay off". */
    fun relays(): List<String> {
        val configured = System.getProperty(RELAYS_PROPERTY) ?: return N0_PUBLIC_RELAYS
        return configured.split(',').map { it.trim() }.filter { it.isNotEmpty() && it != "off" }
    }

    fun authToken(): String? = System.getProperty(TOKEN_PROPERTY)?.trim()?.ifEmpty { null }

    /**
     * The relay to use as "home": every relay is probed at once (three `GET /ping` on one keep-alive
     * connection, the first warming it up, so DNS/TCP/TLS do not skew the comparison) and the one
     * with the lowest latency wins, with the PC's timezone breaking near-ties (see [choose]).
     * The first relay of the list when none answers. Null when the relay is turned off.
     */
    fun pickHome(relays: List<String> = relays(), http: HttpClient = probeClient): String? {
        if (relays.isEmpty()) return null
        val probes = LinkedHashMap<String, CompletableFuture<Long?>>()
        for (url in relays) probes[url] = probeRelay(http, url)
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
        val home = choose(latencies, TimeZone.getDefault().id) ?: relays.first()
        val latency = latencies[home]
        if (latency == null) {
            Hopline.LOG.info("No relay answered the latency probe; using {}", home)
        } else {
            Hopline.LOG.info("Home relay: {} ({} ms)", home, latency)
        }
        return home
    }

    /**
     * Picks the home relay from measured latencies, in milliseconds (`null` = no reply).
     * The fastest relay wins unless another relay is within max(15 ms, 15 %) of it *and* lies in
     * the region of [tz]: Europe and Africa timezones are "eu", America is "us", Asia, Australia
     * and Pacific are "ap"; n0's euc1 is "eu", use1/usw1 "us" and aps1 "ap", and other relays
     * have no region. Relays with no reply are ignored; when none answered, the first relay of the
     * map is used. The keys can be relay URLs or region names. Returns null only for an empty map.
     */
    fun choose(latencies: Map<String, Long?>, tz: String): String? {
        if (latencies.isEmpty()) return null
        val answered = latencies.entries.filter { it.value != null }.sortedBy { it.value }
        if (answered.isEmpty()) return latencies.keys.first()
        val fastest = answered.first()
        val fastestMs = fastest.value!!
        val tieBand = maxOf(TIE_MIN_MILLIS, fastestMs * TIE_FRACTION)
        val contenders = answered.filter { it.value!! - fastestMs <= tieBand }
        val region = timezoneRegion(tz)
        if (region != null) {
            contenders.firstOrNull { relayRegion(it.key) == region }?.let { return it.key }
        }
        return fastest.key
    }

    /**
     * Three `GET /ping` in a row on the same [HttpClient] (HTTP keep-alive): the first warms the
     * connection and only counts when it is the only success; the latency is the lowest of the
     * second and third replies. Null when none succeeded.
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

    private fun relayRegion(relay: String): String? = when (regionOf(relay)) {
        "euc1" -> "eu"
        "use1", "usw1" -> "us"
        "aps1" -> "ap"
        else -> null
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
