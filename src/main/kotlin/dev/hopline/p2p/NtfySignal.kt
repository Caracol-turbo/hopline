package dev.hopline.p2p

import com.google.gson.JsonParser
import dev.hopline.DevFlags
import dev.hopline.Hopline
import dev.hopline.compat.WireCompat
import dev.hopline.util.Hashing
import dev.hopline.util.toHex
import java.io.IOException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.stream.Stream
import kotlin.math.min

private const val NTFY_BASE_PROPERTY = "hopline.ntfy.base"
private const val NTFY_BASE_LEGACY_PROPERTY = "permalan.ntfy.base"
private const val NTFY_DEFAULT_BASE = "https://ntfy.sh"
private const val CONNECT_TIMEOUT_SECONDS = 5L
private const val PUBLISH_TIMEOUT_SECONDS = 5L
private const val THREAD_NAME = "Hopline-Ntfy"
private val RECONNECT_BACKOFF_SECONDS = intArrayOf(2, 5, 10, 30)
private const val STABLE_CONNECTION_NANOS = 60_000_000_000L

private val httpClient: HttpClient = HttpClient.newBuilder()
    .connectTimeout(Duration.ofSeconds(CONNECT_TIMEOUT_SECONDS))
    .build()

private fun ntfyBase(): String =
    (DevFlags.prop(NTFY_BASE_PROPERTY, NTFY_BASE_LEGACY_PROPERTY) ?: NTFY_DEFAULT_BASE).trimEnd('/')

private fun closeQuietly(stream: Stream<String>) {
    try {
        stream.close()
    } catch (_: Exception) {
    }
}

object NtfySignal {

    fun enabled(): Boolean = ntfyBase().isNotEmpty()

    fun topic(worldKey: String, hostPubB64: String): String {
        val input = "${WireCompat.NTFY_TOPIC_PREFIX}$worldKey|$hostPubB64".toByteArray(Charsets.UTF_8)
        return "pl" + Hashing.sha256(input).toHex().substring(0, 40)
    }

    fun key(worldKey: String, hostPubB64: String): ByteArray =
        Hashing.sha256("${WireCompat.NTFY_KEY_PREFIX}$worldKey|$hostPubB64".toByteArray(Charsets.UTF_8))

    fun seal(key: ByteArray, plain: ByteArray): String = SignalCrypto.seal(key, plain)

    fun open(key: ByteArray, text: String): ByteArray? = SignalCrypto.open(key, text)

    fun publish(topic: String, text: String): Boolean {
        return try {
            val base = ntfyBase()
            if (base.isEmpty()) return false
            val request = HttpRequest.newBuilder(URI.create("$base/$topic"))
                .timeout(Duration.ofSeconds(PUBLISH_TIMEOUT_SECONDS))
                .header("Content-Type", "text/plain")
                .POST(HttpRequest.BodyPublishers.ofString(text, Charsets.UTF_8))
                .build()
            val response = httpClient.send(request, HttpResponse.BodyHandlers.discarding())
            response.statusCode() in 200..299
        } catch (_: Exception) {
            false
        }
    }

    class Subscriber(
        private val topic: String,
        private val onMessage: (String) -> Unit,
    ) {
        @Volatile
        private var stateValue: String = "connecting"

        val state: String
            get() = stateValue

        @Volatile
        private var stopped = false

        @Volatile
        private var future: CompletableFuture<HttpResponse<Stream<String>>>? = null

        @Volatile
        private var activeBody: Stream<String>? = null

        @Volatile
        private var worker: Thread? = null

        @Synchronized
        fun start() {
            if (worker?.isAlive == true) return
            stopped = false
            stateValue = "connecting"
            val thread = Thread(::runLoop, THREAD_NAME)
            thread.isDaemon = true
            worker = thread
            thread.start()
        }

        @Synchronized
        fun stop() {
            stopped = true
            stateValue = "stopped"
            future?.cancel(true)
            future = null
            activeBody?.let { closeQuietly(it) }
            worker?.interrupt()
        }

        private fun runLoop() {
            var backoffIndex = 0
            // One WARN with the cause per outage, then DEBUG: an unreachable ntfy (e.g. behind some VPNs) must not
            // fill the log every 35 s; signaling also goes through the relay.
            var failuresInRow = 0
            var lastCause: String? = null
            while (!stopped) {
                var connected = false
                var connectedAt = 0L
                var body: Stream<String>? = null
                try {
                    if (ntfyBase().isEmpty()) throw IOException("ntfy disabled")
                    val uri = URI.create("${ntfyBase()}/${topic}/json?since=60s")
                    val request = HttpRequest.newBuilder(uri)
                        .header("Accept", "application/x-ndjson")
                        .GET()
                        .build()
                    val pending = httpClient.sendAsync(request, HttpResponse.BodyHandlers.ofLines())
                    future = pending
                    if (stopped) {
                        pending.cancel(true)
                        break
                    }
                    val response = pending.get()
                    val responseBody = response.body()
                    body = responseBody
                    activeBody = responseBody
                    if (response.statusCode() !in 200..299) {
                        throw IOException("HTTP " + response.statusCode())
                    }
                    if (stopped) break
                    connected = true
                    connectedAt = System.nanoTime()
                    stateValue = "connected"
                    if (failuresInRow > 0) {
                        Hopline.LOG.info("P2P ntfy: subscribed again after {} failed attempt(s)", failuresInRow)
                    } else {
                        Hopline.LOG.info("P2P ntfy: subscribed")
                    }
                    failuresInRow = 0
                    val iterator = responseBody.iterator()
                    while (!stopped && iterator.hasNext()) {
                        val line = iterator.next()
                        if (stopped) break
                        deliver(line)
                    }
                } catch (e: Exception) {
                    val root = generateSequence(e as Throwable) { it.cause }.last()
                    lastCause = root.javaClass.simpleName + (root.message?.let { ": " + it.take(120) } ?: "")
                } finally {
                    activeBody = null
                    future = null
                    body?.let { closeQuietly(it) }
                }
                if (stopped) break
                val lastedNanos = if (connected) System.nanoTime() - connectedAt else 0L
                if (lastedNanos > STABLE_CONNECTION_NANOS) backoffIndex = 0
                val waitSeconds = RECONNECT_BACKOFF_SECONDS[min(backoffIndex, RECONNECT_BACKOFF_SECONDS.size - 1)]
                backoffIndex = min(backoffIndex + 1, RECONNECT_BACKOFF_SECONDS.size - 1)
                stateValue = "retrying"
                if (!connected) failuresInRow++
                when {
                    connected -> Hopline.LOG.info("P2P ntfy: connection lost, retrying in {} s", waitSeconds)
                    failuresInRow == 1 -> Hopline.LOG.warn(
                        "P2P ntfy: cannot reach the notification server ({}); retrying quietly, the relay still carries join requests",
                        lastCause ?: "unknown",
                    )
                    else -> Hopline.LOG.debug("P2P ntfy: still unreachable ({}), retry {} in {} s", lastCause, failuresInRow, waitSeconds)
                }
                try {
                    Thread.sleep(waitSeconds * 1000L)
                } catch (_: InterruptedException) {
                }
            }
        }

        private fun deliver(line: String) {
            try {
                val parsed = JsonParser.parseString(line)
                if (!parsed.isJsonObject) return
                val obj = parsed.asJsonObject
                val event = obj.get("event")
                if (event == null || !event.isJsonPrimitive || !event.asJsonPrimitive.isString || event.asString != "message") return
                val message = obj.get("message")
                if (message == null || !message.isJsonPrimitive || !message.asJsonPrimitive.isString) return
                onMessage(message.asString)
            } catch (_: Exception) {
            }
        }
    }
}
