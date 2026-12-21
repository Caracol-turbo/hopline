package dev.hopline.p2p

import dev.hopline.Hopline
import dev.hopline.join.TunnelGuests
import dev.hopline.transport.Transport
import dev.hopline.transport.UpnpClient
import dev.hopline.transport.UpnpMapping
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import java.security.KeyPair
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.locks.ReentrantLock

class P2pHost(
    /** Extra signaling through a shared folder (PermaLAN's cloud); null = relay and ntfy only. */
    private val store: SignalStore?,
    private val roomId: String,
    private val lanPort: Int,
    private val keyFile: Path,
    private val stunServers: List<Endpoint> = Candidates.DEFAULT_STUN_SERVERS,
    private val upnpUdp: Endpoint? = null,
    private val includeLoopback: Boolean = false,
    private val candidateTransform: ((List<Candidate>) -> List<Candidate>)? = null,
    private val useUpnp: Boolean = false,
) {
    private val started = AtomicBoolean(false)
    private val stopped = AtomicBoolean(false)
    private val presenceResponder = PresenceResponder()
    private val handledSignals = HashSet<String>()
    private val readAttempts = HashMap<String, Int>()
    private val handledRequestIds = HashSet<String>()
    private val handledFailReportIds = HashSet<String>()

    /** Called with the guest name when a guest reports (via ntfy) that its P2P connection failed. */
    @Volatile
    var onGuestP2pFailed: ((String) -> Unit)? = null

    /** Called with a rebuilt offer when the home relay changes after [start], so new guests get the new relay URL. */
    @Volatile
    var onRelayChanged: ((Transport) -> Unit)? = null

    /**
     * Whether the one-time re-check may move the home relay: an offer already handed out (an invite
     * someone copied) still names the old relay, which the switch closes. Null: never move.
     */
    var canSwitchRelay: (() -> Boolean)? = null

    @Volatile
    private var offerPubRaw: ByteArray? = null
    @Volatile
    private var offerCandidates: List<Candidate>? = null
    @Volatile
    private var offerVoicePort: Int? = null
    @Volatile
    private var offerVoices: List<VoiceSpec> = emptyList()

    @Volatile
    private var engine: P2pEngine? = null

    @Volatile
    private var voiceBridges: List<HostVoiceBridge> = emptyList()

    @Volatile
    private var pollThread: Thread? = null
    private var keepaliveThread: Thread? = null

    @Volatile
    private var recheckThread: Thread? = null

    @Volatile
    private var ntfySubscriber: NtfySignal.Subscriber? = null

    /** Connection to our home relay, where guests send their join requests instantly. */
    @Volatile
    private var relayClient: dev.hopline.p2p.relay.RelayClient? = null

    private val relayRestartLock = Any()

    /** Relay restarts this host session made because its token was rejected (at most [MAX_RELAY_RESTARTS]). */
    @Volatile
    private var relayRestarts = 0

    @Volatile
    private var upnpMapping: UpnpMapping? = null

    fun start(): Transport? {
        if (stopped.get() || !started.compareAndSet(false, true)) return null
        P2pDiagnostics.reset()

        val keyPair = loadOrCreateKeyPair(keyFile)
        val pubRaw = Crypto.encodePublicKey(keyPair.public)

        val eng = try {
            P2pEngine()
        } catch (e: Exception) {
            Hopline.LOG.warn("Failed to open P2P UDP socket: {}", e.message)
            return null
        }

        val effectiveUpnp = if (useUpnp && upnpUdp == null) {
            try {
                setUpnpMapping(eng.localPort)
            } catch (e: Exception) {
                Hopline.LOG.warn("P2P UPnP setup failed: {}", e.message)
                null
            }
        } else {
            upnpUdp
        }

        val candidates = try {
            var gathered = Candidates.gather(eng.channel, eng.localPort, effectiveUpnp, stunServers)
            if (!eng.supportsIpv6) {
                gathered = gathered.filterNot { it.kind == "local6" || it.endpoint.host.contains(':') }
            }
            if (includeLoopback) {
                gathered = (gathered + Candidate("local4", Endpoint("127.0.0.1", eng.localPort)))
                    .distinctBy { it.endpoint }
            }
            if (candidateTransform != null) {
                gathered = candidateTransform.invoke(gathered)
            }
            Candidates.orderIpv6First(gathered)
        } catch (e: Exception) {
            Hopline.LOG.warn("Failed to gather P2P candidates: {}", e.message)
            eng.close()
            return null
        }

        val kindCounts = Candidates.formatKindCounts(candidates)
        P2pDiagnostics.localCandidates = kindCounts
        Hopline.LOG.info(
            "P2P candidates: {} total ({})",
            candidates.size,
            kindCounts,
        )

        if (stopped.get()) {
            eng.close()
            return null
        }

        eng.start()
        engine = eng

        if (store != null) {
            val thread = Thread({
                runPollLoop(store, eng, keyPair, candidates)
            }, "Hopline-P2P-Signal").apply { isDaemon = true }
            pollThread = thread
            thread.start()
        }

        // Carrier-grade NATs drop idle UDP mappings in as little as ~30 s. The public address we
        // publish in the offer must stay valid until a guest joins, so keep the mapping warm by
        // sending a STUN binding request from the same socket every KEEPALIVE_INTERVAL_MS.
        val keepalive = Thread({ runKeepalive(eng) }, "Hopline-P2P-Keepalive").apply { isDaemon = true }
        keepaliveThread = keepalive
        keepalive.start()

        if (NtfySignal.enabled() && !stopped.get()) {
            try {
                val pubB64 = P2pSignal.encodeBase64(pubRaw)
                val ntfyKey = NtfySignal.key(roomId, pubB64)
                val sub = NtfySignal.Subscriber(NtfySignal.topic(roomId, pubB64)) { text ->
                    handleSealedSignal(ntfyKey, text, "ntfy", keyPair, candidates)
                }
                ntfySubscriber = sub
                P2pDiagnostics.ntfyStateProvider = { sub.state }
                sub.start()
            } catch (e: Exception) {
                Hopline.LOG.warn("P2P ntfy subscriber failed to start: {}", e.message)
                P2pDiagnostics.ntfyStateProvider = null
                ntfySubscriber = null
            }
        }

        val voices = VoiceMods.hostEndpoints(lanPort)
        val voicePort = voices.firstOrNull { it.mod == VoiceMod.SVC }?.port
        val voiceSpecs = voices.map { VoiceSpec(it.mod.id, it.port, it.mod.channel) }
        offerPubRaw = pubRaw
        offerCandidates = candidates
        offerVoicePort = voicePort
        offerVoices = voiceSpecs
        val relay = if (stopped.get()) null else startRelay(pubRaw, keyPair, candidates)

        Hopline.LOG.info("P2P host listening on UDP port {} with {} candidate(s)", eng.localPort, candidates.size)
        P2pDiagnostics.listening = true
        TunnelGuests.hosting = true
        voiceBridges = voices.map { HostVoiceBridge(eng, it.port, it.mod.channel) }
        VoiceStatus.hosting = voices
        return P2pSignal.encodeOffer(pubRaw, candidates, relay?.relayUrl, relay?.let { relayIdentity?.endpointId }, voicePort, voiceSpecs)
    }

    @Volatile
    private var relayIdentity: dev.hopline.p2p.relay.RelayIdentity? = null

    /**
     * Connects to the closest relay so guests can reach us there in milliseconds (the cloud file
     * and ntfy stay as fallbacks). Returns null when the relay is turned off or fails to start.
     */
    private fun startRelay(
        pubRaw: ByteArray,
        keyPair: KeyPair,
        candidates: List<Candidate>,
    ): dev.hopline.p2p.relay.RelayClient? = try {
        var home = dev.hopline.p2p.relay.RelayMap.pickHome()
        if (home != null && dev.hopline.p2p.relay.RelayMap.ownRelayUnanswered()) {
            // Our relays did not answer the first probe (often a cold network right after launch):
            // probe once more before the relay goes into the offer, where it can no longer change.
            Thread.sleep(START_REPROBE_DELAY_MS)
            Hopline.LOG.info("Own relay did not answer; probing the relays again")
            home = dev.hopline.p2p.relay.RelayMap.pickHome() ?: home
        }
        if (home == null) {
            null
        } else {
            val identity = dev.hopline.p2p.relay.RelayIdentity.loadOrCreate(keyFile.resolveSibling("relay-key"))
            relayIdentity = identity
            val client = connectRelay(home, identity, pubRaw, keyPair, candidates)
            val relayMap = dev.hopline.p2p.relay.RelayMap
            if (shouldRecheck(relayMap.lastPick, relayMap.relays(), false)) {
                scheduleRelayRecheck(pubRaw, keyPair, candidates)
            }
            client
        }
    } catch (e: Exception) {
        Hopline.LOG.warn("P2P relay failed to start: {}", e.message)
        null
    }

    private fun connectRelay(
        home: String,
        identity: dev.hopline.p2p.relay.RelayIdentity,
        pubRaw: ByteArray,
        keyPair: KeyPair,
        candidates: List<Candidate>,
    ): dev.hopline.p2p.relay.RelayClient {
        val signalKey = NtfySignal.key(roomId, P2pSignal.encodeBase64(pubRaw))
        var ref: dev.hopline.p2p.relay.RelayClient? = null
        val client = dev.hopline.p2p.relay.RelayClient(
            relayUrl = home,
            identity = identity,
            onDatagram = { source, data ->
                val presence = dev.hopline.p2p.relay.RelaySignal.decode(
                    data,
                    dev.hopline.p2p.relay.RelaySignal.KIND_PRESENCE,
                )
                val sealed = if (presence == null) dev.hopline.p2p.relay.RelaySignal.decode(data) else null
                if (presence != null) {
                    answerPresence(ref, signalKey, source, presence)
                } else if (sealed != null) {
                    handleSealedSignal(signalKey, sealed, "relay", keyPair, candidates)
                } else {
                    // Session traffic of a guest using the relay path.
                    engine?.onRelayDatagram(source, data)
                }
            },
            authToken = dev.hopline.p2p.relay.RelayMap.tokenFor(home),
            onStateChange = { state ->
                if (state == dev.hopline.p2p.relay.RelayClient.State.CONNECTED ||
                    state == dev.hopline.p2p.relay.RelayClient.State.RATE_LIMITED
                ) {
                    engine?.onRelayLimited(state == dev.hopline.p2p.relay.RelayClient.State.RATE_LIMITED)
                }
            },
            onDenied = { reason ->
                dev.hopline.p2p.relay.RelayMap.markUnhealthy(home, reason)
                restartRelayOnDenied(pubRaw, keyPair, candidates, home)
            },
        )
        ref = client
        engine?.attachRelay({ peer, bytes -> client.send(peer, bytes) }, home, { client.queuedSends() })
        relayClient = client
        P2pDiagnostics.relayProvider = { client.relayUrl to client.state.name.lowercase() }
        client.start()
        return client
    }

    /** Answers a server-list presence ping (sealed with the signaling key); never throws, rate-limited. */
    private fun answerPresence(
        relay: dev.hopline.p2p.relay.RelayClient?,
        signalKey: ByteArray,
        source: ByteArray,
        sealed: String,
    ) {
        try {
            if (relay == null) return
            val plain = NtfySignal.open(signalKey, sealed) ?: return
            val nonce = Presence.decodePing(plain) ?: return
            if (!presenceResponder.allow(source)) return
            val ack = NtfySignal.seal(signalKey, Presence.encodeAck(nonce))
            relay.send(
                source,
                dev.hopline.p2p.relay.RelaySignal.encode(dev.hopline.p2p.relay.RelaySignal.KIND_PRESENCE_ACK, ack),
            )
        } catch (_: Exception) {
            // A malformed or abusive ping is never worth more than ignoring it.
        }
    }

    /** Backs off from a relay that rejected our token: re-picks a home, once per denial, up to [MAX_RELAY_RESTARTS]. */
    private fun restartRelayOnDenied(
        pubRaw: ByteArray,
        keyPair: KeyPair,
        candidates: List<Candidate>,
        failedHome: String,
    ) {
        synchronized(relayRestartLock) {
            if (stopped.get() || relayRestarts >= MAX_RELAY_RESTARTS) return
            relayRestarts++
        }
        Thread({
            try {
                if (stopped.get()) return@Thread
                val next = dev.hopline.p2p.relay.RelayMap.pickHome() ?: return@Thread
                if (next == failedHome || stopped.get()) return@Thread
                switchRelay(failedHome, next, pubRaw, keyPair, candidates)
            } catch (e: Exception) {
                Hopline.LOG.warn("P2P relay restart failed: {}", e.message)
            }
        }, "Hopline-Relay-Restart").apply { isDaemon = true }.start()
    }

    /**
     * Switches the home relay connection from [from] to [to]: connects the new client, closes the
     * old one and republishes the offer so new guests get the new relay URL. Null when stopped,
     * without a relay identity or when the connection fails.
     */
    private fun switchRelay(
        from: String,
        to: String,
        pubRaw: ByteArray,
        keyPair: KeyPair,
        candidates: List<Candidate>,
    ): dev.hopline.p2p.relay.RelayClient? {
        synchronized(relayRestartLock) {
            if (stopped.get()) return null
            val identity = relayIdentity ?: return null
            Hopline.LOG.info(
                "P2P relay: switching from {} to {}",
                dev.hopline.p2p.relay.RelayMap.regionOf(from),
                dev.hopline.p2p.relay.RelayMap.regionOf(to),
            )
            val old = relayClient
            val replacement = connectRelay(to, identity, pubRaw, keyPair, candidates)
            if (old != null && old !== replacement) runCatching { old.close() }
            publishOffer(to)
            return replacement
        }
    }

    /** Rebuilds the host offer with [relayUrl] and hands it to [onRelayChanged] after a relay switch. */
    private fun publishOffer(relayUrl: String?) {
        val pubRaw = offerPubRaw ?: return
        val candidates = offerCandidates ?: return
        val offer = P2pSignal.encodeOffer(pubRaw, candidates, relayUrl, relayIdentity?.endpointId, offerVoicePort, offerVoices)
        onRelayChanged?.invoke(offer)
    }

    /** Schedules the one-time home-relay re-check [RELAY_RECHECK_DELAY_MS] after start. */
    private fun scheduleRelayRecheck(pubRaw: ByteArray, keyPair: KeyPair, candidates: List<Candidate>) {
        val thread = Thread({
            runRelayRecheck(pubRaw, keyPair, candidates)
        }, "Hopline-Relay-Recheck").apply { isDaemon = true }
        recheckThread = thread
        thread.start()
    }

    /**
     * One-time re-check after start: when the first pick was FASTEST (an n0 relay beat ours) or
     * NO_REPLY (no relay answered, so the first one was used), no guest uses the relay path and a
     * fresh probe picks our own relay, move to it.
     */
    private fun runRelayRecheck(pubRaw: ByteArray, keyPair: KeyPair, candidates: List<Candidate>) {
        try {
            Thread.sleep(RELAY_RECHECK_DELAY_MS)
        } catch (_: InterruptedException) {
            return
        }
        if (stopped.get()) return
        val eng = engine ?: return
        val relayMap = dev.hopline.p2p.relay.RelayMap
        if (!shouldRecheck(relayMap.lastPick, relayMap.relays(), eng.hasRelaySessions())) return
        // Only a host that republishes its offer, and whose current offer nobody holds yet, may move.
        if (onRelayChanged == null || canSwitchRelay?.invoke() != true) return
        val next = try {
            relayMap.pickHome()
        } catch (e: Exception) {
            Hopline.LOG.warn("P2P relay re-check failed: {}", e.message)
            return
        } ?: return
        val pick = relayMap.lastPick
        val current = relayClient?.relayUrl ?: return
        if (stopped.get() || next == current || !relayMap.isOwnRelay(next)) return
        val switched = try {
            switchRelay(current, next, pubRaw, keyPair, candidates)
        } catch (e: Exception) {
            Hopline.LOG.warn("P2P relay re-check switch failed: {}", e.message)
            null
        }
        if (switched != null) {
            Hopline.LOG.info(
                "P2P relay: re-check moved home relay to {} ({} ms)",
                relayMap.regionOf(next),
                pick?.latencyMs ?: 0L,
            )
        }
    }

    /** A join request or failure report sealed with the world's signaling key (ntfy or relay). */
    private fun handleSealedSignal(
        key: ByteArray,
        sealedText: String,
        via: String,
        keyPair: KeyPair,
        candidates: List<Candidate>,
    ) {
        val bytes = NtfySignal.open(key, sealedText) ?: return
        val failReport = P2pSignal.decodeFailReport(bytes)
        if (failReport != null) {
            handleFailReport(failReport)
        } else {
            P2pSignal.decodeRequest(bytes)?.let { handleRequest(it, via, keyPair, candidates) }
        }
    }

    private fun runKeepalive(eng: P2pEngine) {
        val targets = stunServers.take(2)
        var failures = 0
        while (!stopped.get() && !Thread.currentThread().isInterrupted) {
            try {
                Thread.sleep(KEEPALIVE_INTERVAL_MS)
            } catch (_: InterruptedException) {
                return
            }
            if (stopped.get()) return
            for (server in targets) {
                try {
                    val txId = ByteArray(12).also { keepaliveRng.nextBytes(it) }
                    val target = java.net.InetSocketAddress(java.net.InetAddress.getByName(server.host), server.port)
                    eng.channel.send(java.nio.ByteBuffer.wrap(Stun.encodeBindingRequest(txId)), target)
                    failures = 0
                } catch (e: Exception) {
                    if (++failures == 3) Hopline.LOG.info("P2P keepalive failing: {}", e.message)
                }
            }
        }
    }

    fun stats(): List<P2pSessionStats> = engine?.stats() ?: emptyList()

    /** Health of the host's relay, or null while not hosting. */
    fun relayHealth(): RelayHealth? = engine?.relayHealth()

    fun stop() {
        if (!stopped.compareAndSet(false, true)) return
        // Keep the relay and the engine open until the guests' last packets (the "Server closed"
        // disconnect when the host quits) have left every KCP buffer, relay queue and bridge socket.
        val eng = engine
        if (eng != null) {
            val startedNs = System.nanoTime()
            val drained = eng.drain(STOP_DRAIN_TIMEOUT_MS)
            val elapsedMs = (System.nanoTime() - startedNs) / 1_000_000L
            Hopline.LOG.debug("P2P host stop: drained in {} ms (timed out: {})", elapsedMs, !drained)
        }
        P2pDiagnostics.listening = false
        TunnelGuests.hosting = false
        val sub = ntfySubscriber
        ntfySubscriber = null
        P2pDiagnostics.ntfyStateProvider = null
        if (sub != null) {
            try {
                sub.stop()
            } catch (_: Exception) {
            }
        }
        relayClient?.let { runCatching { it.close() } }
        relayClient = null
        P2pDiagnostics.relayProvider = null
        pollThread?.interrupt()
        pollThread = null
        keepaliveThread?.interrupt()
        keepaliveThread = null
        recheckThread?.interrupt()
        recheckThread = null
        voiceBridges.forEach { it.close() }
        VoiceStatus.hosting = emptyList()
        voiceBridges = emptyList()
        engine?.close()
        engine = null
        val mapping = upnpMapping
        upnpMapping = null
        if (mapping != null) {
            try {
                UpnpClient.unmap(mapping)
            } catch (_: Exception) {
            }
        }
    }

    private fun setUpnpMapping(port: Int): Endpoint? {
        val lock = ReentrantLock()
        val changed = lock.newCondition()
        var result: UpnpMapping? = null
        var abandoned = false
        val worker = Thread({
            try {
                val gateway = UpnpClient.discover()
                if (gateway == null) {
                    P2pDiagnostics.upnp = "no_router"
                    Hopline.LOG.info("P2P UPnP: no UPnP router found")
                    return@Thread
                }
                val mapping = UpnpClient.map(gateway, port, "Hopline P2P", protocol = "UDP")
                if (mapping == null) {
                    P2pDiagnostics.upnp = "refused"
                    Hopline.LOG.info("P2P UPnP: router refused the UDP mapping")
                    return@Thread
                }
                if (!UpnpClient.isPublicIpv4(mapping.externalIp)) {
                    P2pDiagnostics.upnp = "cgnat"
                    Hopline.LOG.info("P2P UPnP: router mapped the port but its WAN address is not public (double NAT/CGNAT)")
                    try {
                        UpnpClient.unmap(mapping)
                    } catch (_: Exception) {
                    }
                    return@Thread
                }
                var discard = false
                lock.lock()
                try {
                    if (abandoned || stopped.get()) {
                        discard = true
                    } else {
                        result = mapping
                    }
                } finally {
                    lock.unlock()
                }
                if (discard) {
                    try {
                        UpnpClient.unmap(mapping)
                    } catch (_: Exception) {
                    }
                }
            } catch (e: Exception) {
                Hopline.LOG.warn("P2P UPnP setup failed: {}", e.message)
            } finally {
                lock.lock()
                try {
                    changed.signalAll()
                } finally {
                    lock.unlock()
                }
            }
        }, "Hopline-P2P-UPnP").apply {
            isDaemon = true
            start()
        }

        val mapping: UpnpMapping?
        lock.lock()
        try {
            val deadlineNs = System.nanoTime() + UPNP_SETUP_TIMEOUT_MS * 1_000_000L
            while (result == null && worker.isAlive) {
                val remainingNs = deadlineNs - System.nanoTime()
                if (remainingNs <= 0) break
                changed.awaitNanos(remainingNs)
            }
            if (result == null) abandoned = true
            mapping = result
        } finally {
            lock.unlock()
        }
        if (mapping == null) return null
        upnpMapping = mapping
        if (stopped.get()) {
            upnpMapping = null
            try {
                UpnpClient.unmap(mapping)
            } catch (_: Exception) {
            }
            return null
        }
        P2pDiagnostics.upnp = "mapped"
        Hopline.LOG.info("P2P UPnP: UDP port mapped (public)")
        return Endpoint(mapping.externalIp, mapping.externalPort)
    }

    private fun runPollLoop(store: SignalStore, eng: P2pEngine, keyPair: KeyPair, localCandidates: List<Candidate>) {
        val prefix = P2pSignal.requestPrefix(roomId)
        while (!stopped.get() && !Thread.currentThread().isInterrupted) {
            try {
                pollOnce(store, eng, keyPair, prefix, localCandidates)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                break
            } catch (e: Exception) {
                Hopline.LOG.warn("P2P signaling poll failed: {}", e.message)
            }
            try {
                Thread.sleep(SIGNAL_POLL_INTERVAL_MS)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                break
            }
        }
    }

    private fun pollOnce(
        store: SignalStore,
        eng: P2pEngine,
        keyPair: KeyPair,
        prefix: String,
        localCandidates: List<Candidate>,
    ) {
        val files = store.listQuick(prefix)
        Hopline.LOG.debug("P2P signaling poll: {} file(s) listed", files.size)
        for (file in files) {
            if (stopped.get()) return
            if (!file.path.endsWith(".json")) continue
            val listKey = "${file.path}#${file.etag}"
            if (listKey in handledSignals) continue

            val versioned = store.readSmall(file.path)
            if (versioned == null) {
                // Not readable yet (slow backend: listed but not visible for reads) -> retry next poll.
                val attempts = (readAttempts[file.path] ?: 0) + 1
                readAttempts[file.path] = attempts
                if (attempts >= MAX_READ_ATTEMPTS) {
                    Hopline.LOG.info(
                        "P2P: signaling request file unreadable after {} attempt(s), giving up (age at listing unknown)",
                        attempts,
                    )
                    handledSignals.add(listKey)
                    readAttempts.remove(file.path)
                } else {
                    Hopline.LOG.info(
                        "P2P: signaling request file not readable yet (attempt {}/{}), will retry next poll",
                        attempts,
                        MAX_READ_ATTEMPTS,
                    )
                }
                continue
            }
            readAttempts.remove(file.path)
            val readKey = "${file.path}#${versioned.etag}"
            handledSignals.add(listKey)
            handledSignals.add(readKey)

            val hostPubB64 = P2pSignal.encodeBase64(Crypto.encodePublicKey(keyPair.public))
            val req = P2pSignal.decodeCloudRequest(NtfySignal.key(roomId, hostPubB64), versioned.bytes)
            if (req == null) {
                Hopline.LOG.debug("P2P: could not decode signaling request file (encrypted with a wrong key or bad format), ignoring it")
                continue
            }
            handleRequest(req, "drive", keyPair, localCandidates)
        }
    }

    @Synchronized
    private fun handleFailReport(report: P2pFailReport) {
        if (stopped.get()) return
        val ageMs = now() - report.t
        if (ageMs > maxAge(P2pSignal.MAX_FAIL_REPORT_AGE_MS)) {
            Hopline.LOG.info(
                "P2P: skipping stale failure report (age={} s, limit={} s)",
                ageMs / 1000,
                P2pSignal.MAX_FAIL_REPORT_AGE_MS / 1000,
            )
            return
        }
        if (!handledFailReportIds.add(report.id)) {
            Hopline.LOG.debug("P2P: failure report {} already handled, skipping", report.id)
            return
        }
        val guestName = report.name.takeIf { it.isNotBlank() } ?: report.id
        Hopline.LOG.info("P2P: guest '{}' reported that its P2P connection failed", guestName)
        try {
            onGuestP2pFailed?.invoke(guestName)
        } catch (e: Exception) {
            Hopline.LOG.warn("P2P: failure report callback failed: {}", e.message)
        }
    }

    @Synchronized
    private fun handleRequest(
        req: ClientRequest,
        via: String,
        keyPair: KeyPair,
        localCandidates: List<Candidate>,
    ) {
        if (stopped.get()) return
        val eng = engine ?: return
        if (req.id in handledRequestIds) {
            Hopline.LOG.debug("P2P: signaling request {} already handled, skipping ({})", req.id, via)
            return
        }
        val ageMs = now() - req.t
        if (ageMs > maxAge(P2pSignal.MAX_SIGNAL_AGE_MS)) {
            Hopline.LOG.info(
                "P2P: skipping stale signaling request (age={} s, limit={} s)",
                ageMs / 1000,
                P2pSignal.MAX_SIGNAL_AGE_MS / 1000,
            )
            return
        }

        val token = P2pSignal.decodeBase64(req.token)
        if (token == null) {
            Hopline.LOG.info("P2P: signaling request has undecodable token, skipping")
            return
        }
        val eph = P2pSignal.decodeBase64(req.eph)
        if (eph == null) {
            Hopline.LOG.info("P2P: signaling request has undecodable ephemeral key, skipping")
            return
        }
        handledRequestIds.add(req.id)
        val peerName = req.name?.takeIf { it.isNotBlank() } ?: req.id
        val peerCandidates = req.cands.map { it.toCandidate() }

        Hopline.LOG.info(
            "Accepted P2P signaling request from '{}' via {} ({} candidate(s))",
            peerName,
            via,
            peerCandidates.size,
        )
        P2pDiagnostics.lastRequestPeer = peerName
        P2pDiagnostics.lastRequestVia = via
        P2pDiagnostics.lastRequestAtMillis = System.currentTimeMillis()
        P2pDiagnostics.lastSignalDelayMs = ageMs.coerceAtLeast(0L)
        eng.addHostSession(
            sessionId = req.sid,
            peerName = peerName,
            token = token,
            hostStaticPrivate = keyPair.private,
            expectedClientPub = eph,
            peerCandidates = peerCandidates,
            lanPort = lanPort,
            localCandidates = localCandidates,
            // The guest's id on our relay: the session may start there and move to a direct path.
            relayPeer = if (relayClient != null) {
                req.rid?.let { P2pSignal.decodeBase64(it) }?.takeIf { it.size == dev.hopline.p2p.relay.RelayFrames.KEY_SIZE }
            } else {
                null
            },
        )
    }

    private fun loadOrCreateKeyPair(path: Path): KeyPair {
        try {
            if (Files.isRegularFile(path) && Files.size(path) == KEY_FILE_SIZE.toLong()) {
                val raw = Files.readAllBytes(path)
                if (raw.size == KEY_FILE_SIZE) {
                    val priv = Crypto.decodePrivateKey(raw.copyOfRange(0, Crypto.PRIVATE_KEY_SIZE))
                    val pub = Crypto.decodePublicKey(raw.copyOfRange(Crypto.PRIVATE_KEY_SIZE, KEY_FILE_SIZE))
                    return KeyPair(pub, priv)
                }
            }
        } catch (e: Exception) {
            Hopline.LOG.warn("Invalid P2P host key file, regenerating: {}", e.message)
        }

        val generated = Crypto.generateX25519KeyPair()
        val privBytes = Crypto.encodePrivateKey(generated.private)
        val pubBytes = Crypto.encodePublicKey(generated.public)
        val combined = ByteArray(KEY_FILE_SIZE)
        System.arraycopy(privBytes, 0, combined, 0, Crypto.PRIVATE_KEY_SIZE)
        System.arraycopy(pubBytes, 0, combined, Crypto.PRIVATE_KEY_SIZE, Crypto.PUBLIC_KEY_SIZE)

        path.toAbsolutePath().parent?.let { Files.createDirectories(it) }
        Files.write(path, combined)
        applyBestEffortPrivatePermissions(path)
        return generated
    }

    private fun applyBestEffortPrivatePermissions(path: Path) {
        try {
            Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("rw-------"))
            return
        } catch (_: UnsupportedOperationException) {
        } catch (_: Exception) {
        }
        try {
            val f = path.toFile()
            f.setReadable(false, false)
            f.setReadable(true, true)
            f.setWritable(false, false)
            f.setWritable(true, true)
        } catch (_: Exception) {
        }
    }

    /** The store's shared clock, or this PC's clock without a store. */
    private fun now(): Long = store?.serverTimeMillis() ?: System.currentTimeMillis()

    /** Without a store both sides use their own clocks: allow for some clock difference between PCs. */
    private fun maxAge(limitMs: Long): Long = if (store != null) limitMs else maxOf(limitMs, LOCAL_CLOCK_MAX_AGE_MS)

    private companion object {
        private const val LOCAL_CLOCK_MAX_AGE_MS = 300_000L
        const val KEEPALIVE_INTERVAL_MS = 15_000L
        private const val MAX_RELAY_RESTARTS = 2
        private const val RELAY_RECHECK_DELAY_MS = 45_000L
        private const val START_REPROBE_DELAY_MS = 2_000L
        private const val STOP_DRAIN_TIMEOUT_MS = 1_500L
        val keepaliveRng = java.security.SecureRandom()
        private const val KEY_FILE_SIZE = Crypto.PRIVATE_KEY_SIZE + Crypto.PUBLIC_KEY_SIZE
        private const val SIGNAL_POLL_INTERVAL_MS = 2_000L
        private const val MAX_READ_ATTEMPTS = 15
        private const val UPNP_SETUP_TIMEOUT_MS = 6000L
    }
}

/**
 * Whether the one-time post-start re-check can help: the first pick was FASTEST (an n0 relay beat
 * ours) or NO_REPLY (no relay answered, so the first relay of the map was used, often an n0 one),
 * at least one configured relay is our own, and no guest is using the relay path right now.
 */
internal fun shouldRecheck(lastPick: dev.hopline.p2p.relay.RelayMap.RelayPick?, relays: List<String>, hasRelaySessions: Boolean): Boolean =
    !hasRelaySessions &&
        (lastPick?.reason == dev.hopline.p2p.relay.RelayMap.PickReason.FASTEST ||
            lastPick?.reason == dev.hopline.p2p.relay.RelayMap.PickReason.NO_REPLY) &&
        relays.any { dev.hopline.p2p.relay.RelayMap.isOwnRelay(it) }
