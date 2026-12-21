package dev.hopline.client

import dev.hopline.Hopline
import dev.hopline.HoplineHooks
import dev.hopline.client.status.HostStatusSource
import dev.hopline.client.status.HostStatusSources
import dev.hopline.client.status.StatusPlayer
import dev.hopline.client.status.StatusPlayers
import dev.hopline.client.ui.BuiltinStatusSections
import dev.hopline.client.ui.HoplineStatusScreen
import dev.hopline.compat.chatMessage
import dev.hopline.compat.currentScreen
import dev.hopline.auth.KeyStore
import dev.hopline.compat.publishLan
import dev.hopline.compat.show
import dev.hopline.host.HoplineHost
import dev.hopline.invite.InviteSchemes
import dev.hopline.join.ActiveTunnel
import dev.hopline.mixin.HoplineServerAccessor
import dev.hopline.players.HoplinePlayers
import dev.hopline.players.IdentityRegistry
import dev.hopline.players.LocalPlayerDataStore
import dev.hopline.players.PlayerWorld
import dev.hopline.update.UpdateChecker
import net.minecraft.client.Minecraft
import net.minecraft.client.server.IntegratedServer
import net.minecraft.network.chat.Component
import net.minecraft.util.HttpUtil
import net.minecraft.world.level.storage.LevelResource
import java.nio.file.Files

/** Client side of Hopline: the invite flow for the host and housekeeping every tick. */
object HoplineClient {
    /** True while Hopline itself started the player services for the shared world (PermaLAN keeps its own). */
    @Volatile
    private var ownsPlayers = false

    @JvmStatic
    fun ownsPlayers(): Boolean = ownsPlayers && HoplinePlayers.current() != null

    private var updateCheckStarted = false
    private var legacyKeyMigrationStarted = false

    /**
     * True from the moment HoplineJoinScreen hands a `hop1:` join to vanilla until the world
     * loads or a disconnect screen appears. Lets the handshake mixin tell a Hopline join apart
     * from any other server, so a refused non-premium guest gets Hopline's explanation.
     */
    @JvmStatic
    @Volatile
    var lastJoinWasInvite: Boolean = false

    /** Translation key of the reason of the last disconnect screen (e.g. "multiplayer.disconnect.server_shutdown"), or null. */
    @JvmStatic
    @Volatile
    var lastDisconnectReasonKey: String? = null

    /**
     * The integrated server whose stopServer() has returned: vanilla has then disconnected its
     * players, including the guests that reach it through the P2P tunnel.
     */
    @Volatile
    private var lastStoppedServer: java.lang.ref.WeakReference<Any>? = null // weak: never keep a stopped world in memory (B52)

    /** Hopline's own status source: active while HoplineHost shares the current world. */
    private val hostStatusSource = object : HostStatusSource {
        override fun isActive(): Boolean = HoplineHost.current() != null

        override fun routes(): List<String> {
            val session = HoplineHost.current() ?: return emptyList()
            return session.transports().map { routeName(it.type) }.distinct()
        }

        override fun players(): List<StatusPlayer> {
            val session = HoplineHost.current() ?: return emptyList()
            val server = session.server as? IntegratedServer ?: return emptyList()
            val mc = Minecraft.getInstance()
            return StatusPlayers.collect(server, mc.user.profileId, session.p2pHost?.stats() ?: emptyList())
        }

        override fun inviteCode(): String? = HoplineHost.current()?.inviteCode()

        override fun onInviteShared() {
            HoplineHost.current()?.markInviteShared()
        }
    }

    private fun routeName(type: String): String = when (type) {
        "lan" -> "LAN"
        "upnp" -> "UPnP"
        "p2p" -> "P2P"
        "tailscale" -> "Tailscale"
        else -> type
    }

    @JvmStatic
    fun init() {
        ConnectLogMask.install()
        InviteSchemes.register(HopScheme)
        UpdateChecker.register("hopline", "Hopline", "Gnevoo/hopline", "hopline")
        HostStatusSources.register(hostStatusSource)
        BuiltinStatusSections.register()
        RouteHints.register()
    }

    private val nextTickActions = java.util.concurrent.ConcurrentLinkedQueue<Runnable>()

    /**
     * Runs [action] on the client thread on a later tick, once no chat screen is open. Commands typed in chat must
     * open screens through this: they run while the chat screen is still up, and closing it right after would
     * replace whatever screen they opened (`Minecraft.execute` runs at once when already on the client thread).
     */
    @JvmStatic
    fun openNextTick(action: Runnable) {
        nextTickActions.add(action)
    }

    @JvmStatic
    fun tick(mc: Minecraft) {
        if (nextTickActions.isNotEmpty() && mc.currentScreen !is net.minecraft.client.gui.screens.ChatScreen) {
            while (true) {
                val action = nextTickActions.poll() ?: break
                try {
                    action.run()
                } catch (e: Exception) {
                    Hopline.LOG.warn("Deferred client action failed: {}", e.toString())
                }
            }
        }
        if (mc.player != null) {
            dev.hopline.p2p.VoiceStatus.takeGuestNotice()?.let { t ->
                val value = net.minecraft.network.chat.Component.translatable(t.key, *t.args.toTypedArray())
                mc.chatMessage(
                    net.minecraft.network.chat.Component.translatable("hopline.voice.guest_notice", value)
                        .withStyle(net.minecraft.ChatFormatting.GRAY),
                )
            }
        }
        if (!updateCheckStarted) {
            updateCheckStarted = true
            UpdateChecker.startOnce(mc.gameDirectory.toPath().resolve("hopline/update-check.json")) { id ->
                installedVersion(id)
            }
        }
        if (!legacyKeyMigrationStarted) {
            legacyKeyMigrationStarted = true
            val gameDir = mc.gameDirectory.toPath()
            val thread = Thread({
                try {
                    KeyStore.migrateLegacy(gameDir)
                } catch (t: Throwable) {
                    Hopline.LOG.warn("Hopline: could not migrate saved passwords: {}", t.message)
                }
            }, "Hopline legacy password migration")
            thread.isDaemon = true
            thread.start()
        }
        ModConflicts.tick(mc)
        val inWorld = mc.level != null
        if (inWorld) lastJoinWasInvite = false
        ActiveTunnel.tick(inWorld)
        when (val joined = ActiveTunnel.takeJustJoined()) {
            is dev.hopline.api.transport.RouteTunnel -> announceRoute(mc, joined)
            is dev.hopline.p2p.P2pClient -> RouteHints.watchGuest(mc, joined, dev.hopline.join.TransportConnector.lastJoinOfferedTypes)
            else -> Unit
        }
        RouteHints.tickHost(mc)
        // Stop sharing when the shared world is closed, but only once the integrated server has
        // finished stopping: stopServer() disconnects the guests (PlayerList.removeAll), and the
        // tunnel must stay open long enough to flush those last packets to them.
        val session = HoplineHost.current()
        if (session != null && mc.singleplayerServer !== session.server && serverStopped(session.server)) {
            HoplineHost.stop()
            if (ownsPlayers) {
                ownsPlayers = false
                HoplinePlayers.deactivate()
            }
        }
    }

    /** True when the pause menu should show "Invite friends" (singleplayer world, not shared elsewhere). */
    @JvmStatic
    fun canInvite(mc: Minecraft): Boolean {
        val server = mc.singleplayerServer ?: return false
        return !HoplineHooks.inviteHandledElsewhere(server)
    }

    /** Opens the world to LAN if needed, starts sharing it and shows the invite screen. */
    @JvmStatic
    fun invite(mc: Minecraft) {
        val server: IntegratedServer = mc.singleplayerServer ?: run {
            mc.chatMessage(Component.translatable("hopline.invite.singleplayer_only"))
            return
        }
        if (HoplineHooks.inviteHandledElsewhere(server)) {
            mc.chatMessage(Component.translatable("hopline.invite.elsewhere"))
            return
        }
        if (!server.isPublished) {
            HoplineHooks.openingLanForInvite = true
            val ok = try {
                publishLan(server, server.defaultGameType, false, HttpUtil.getAvailablePort())
            } catch (e: Exception) {
                Hopline.LOG.warn("Hopline: could not open the world to LAN: {}", e.message)
                false
            } finally {
                HoplineHooks.openingLanForInvite = false
            }
            if (!ok) {
                mc.chatMessage(Component.translatable("hopline.invite.lan_failed"))
                return
            }
        }
        val keyDir = mc.gameDirectory.toPath().resolve(Hopline.MOD_ID)
        try {
            Files.createDirectories(keyDir)
        } catch (e: Exception) {
            Hopline.LOG.warn("Hopline: could not create {}: {}", keyDir, e.message)
        }
        val worldDir = server.getWorldPath(LevelResource.ROOT)
        val session = HoplineHost.start(
            server = server,
            worldName = server.worldData.levelName,
            worldDir = worldDir,
            port = server.port,
            keyDir = keyDir,
        )
        if (HoplinePlayers.current() == null) {
            val levelId = levelIdOf(server)
            if (levelId != null) {
                val store = LocalPlayerDataStore(worldDir.resolve("hopline"))
                val policy = HoplinePlayers.readPolicy(store)
                HoplinePlayers.activate(server, PlayerWorld(levelId, session.roomId, store, policy))
                ownsPlayers = true
                HoplinePlayers.seedPlayersOnline(server)
            }
        } else {
            HoplinePlayers.reapplyPolicy(server)
        }
        mc.show(HoplineStatusScreen(mc.currentScreen))
    }

    /**
     * Called from IntegratedServerMixin at the end of the constructor. A world that already has
     * identities in <world>/hopline/ keeps them (and its skins) whenever it is opened again.
     */
    @JvmStatic
    fun onIntegratedServerCreated(server: IntegratedServer) {
        try {
            if (HoplineHooks.inviteHandledElsewhere(server)) return
            if (HoplinePlayers.current() != null) return
            val worldDir = server.getWorldPath(LevelResource.ROOT)
            val dir = worldDir.resolve("hopline")
            if (!Files.isRegularFile(dir.resolve(IdentityRegistry.FILE))) return
            val levelId = levelIdOf(server) ?: return
            val store = LocalPlayerDataStore(dir)
            val policy = HoplinePlayers.readPolicy(store)
            HoplinePlayers.activate(server, PlayerWorld(levelId, HoplineHost.roomIdFor(worldDir), store, policy))
            ownsPlayers = true
        } catch (e: Exception) {
            Hopline.LOG.warn("Hopline: players not activated: {}", e.message)
        }
    }

    /**
     * Called from IntegratedServerMixin after IntegratedServer.initServer(): vanilla turns
     * authentication back on there, so the world's online-mode policy has to be applied again.
     */
    @JvmStatic
    fun onIntegratedServerStarted(server: IntegratedServer) {
        HoplinePlayers.reapplyPolicy(server)
    }

    /**
     * Called from IntegratedServerMixin when IntegratedServer.stopServer() has returned, after
     * vanilla sent every remaining player the "Server closed" disconnect. Hosting a world may stop
     * only from then on.
     */
    @JvmStatic
    fun onIntegratedServerStopped(server: IntegratedServer) {
        lastStoppedServer = java.lang.ref.WeakReference(server)
    }

    /** True when [server] has finished stopping, or is not an integrated server that needs waiting for. */
    private fun serverStopped(server: Any): Boolean =
        server !is IntegratedServer || lastStoppedServer?.get() === server

    private fun levelIdOf(server: IntegratedServer): String? =
        (server as? HoplineServerAccessor)?.`hopline$getStorageSource`()?.levelId

    /** Reads "modid@version" entries from [Hopline.modListProvider], splitting at the last '@'. */
    private fun installedVersion(modId: String): String? {
        return try {
            for (entry in Hopline.modListProvider()) {
                val at = entry.lastIndexOf('@')
                if (at > 0 && entry.substring(0, at) == modId) return entry.substring(at + 1)
            }
            null
        } catch (e: Exception) {
            null
        }
    }
    /** Tells a guest who joined through an add-on route how it is connected (the route's summary, once it settles). */
    private fun announceRoute(mc: Minecraft, tunnel: dev.hopline.api.transport.RouteTunnel) {
        Thread({
            try {
                Thread.sleep(3_000)
            } catch (_: InterruptedException) {
                return@Thread
            }
            val text = runCatching { tunnel.summary() }.getOrNull() ?: return@Thread
            mc.execute {
                if (mc.level == null) return@execute
                mc.chatMessage(RouteHints.component(text))
            }
        }, "Hopline-Route-Summary").apply { isDaemon = true }.start()
    }
}
