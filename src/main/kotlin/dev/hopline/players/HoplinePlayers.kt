package dev.hopline.players

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import dev.hopline.Hopline
import dev.hopline.skins.SkinService
import dev.hopline.skins.SkinSettings
import net.minecraft.server.MinecraftServer

/** One hosted world's player data: where its identities and skins live and how it treats joining players. */
internal class PlayerWorld(
    val levelId: String,
    val worldKey: String,
    val store: PlayerDataStore,
    policy: JoinPolicy,
) {
    @Volatile
    var policy: JoinPolicy = policy
}

/** Hopline's own sharing of a singleplayer world: stable identities, skins and the join policy. */
internal object HoplinePlayers {
    const val SETTINGS_FILE = "settings.json"
    private const val MAX_WRITE_ATTEMPTS = 5

    @Volatile
    private var currentWorld: PlayerWorld? = null

    @JvmStatic
    fun current(): PlayerWorld? = currentWorld

    /** Hopline's own sharing: identities + skins from <world>/hopline/, policy from <world>/hopline/settings.json. */
    @JvmStatic
    fun activate(server: MinecraftServer, world: PlayerWorld) {
        currentWorld = world
        val registry = IdentityRegistry(world.store)
        HoplineIdentity.activate(world.levelId, registry)
        registry.loadAsync()
        SkinService.start(server, world.store, world.policy.skins)
        JoinPolicy.applyOnlineMode(server, world.policy.onlineMode)
    }

    /** Re-applies the active world's online-mode policy to [server] (e.g. after vanilla resets authentication). */
    @JvmStatic
    fun reapplyPolicy(server: MinecraftServer) {
        val world = currentWorld ?: return
        JoinPolicy.applyOnlineMode(server, world.policy.onlineMode)
    }

    /** Records the players already online (the host, typically) in the identity registry. */
    @JvmStatic
    fun seedPlayersOnline(server: MinecraftServer) {
        val registry = HoplineIdentity.activeRegistry() ?: return
        val profiles = server.playerList.players.map { it.gameProfile }
        val t = Thread({
            for (profile in profiles) {
                try {
                    val premium = HoplineIdentity.isPremium(server, profile)
                    val canonical = registry.seedHost(profile, premium)
                    Hopline.LOG.info("Recorded {} in the identity registry (same UUID: {})", profile.name, canonical.id == profile.id)
                } catch (e: Throwable) {
                    Hopline.LOG.warn("Could not record {} in the identity registry: {}", profile.name, e.toString())
                }
            }
        }, "Hopline-IdentitySeed")
        t.isDaemon = true
        t.start()
    }

    /** Saves [policy] to settings.json and applies it to the running server. */
    @JvmStatic
    fun updatePolicy(server: MinecraftServer, policy: JoinPolicy) {
        val world = currentWorld ?: return
        world.policy = policy
        writeSettings(world.store, policy)
        JoinPolicy.applyOnlineMode(server, policy.onlineMode)
        SkinService.applySettings(server, policy.skins)
    }

    @JvmStatic
    fun deactivate() {
        currentWorld = null
        HoplineIdentity.deactivate()
        SkinService.stop()
    }

    /** Reads settings.json from [store]; a missing or unreadable file gives [JoinPolicy] defaults. */
    @JvmStatic
    fun readPolicy(store: PlayerDataStore): JoinPolicy {
        val bytes = try {
            store.readSmall(SETTINGS_FILE)?.bytes
        } catch (e: Exception) {
            Hopline.LOG.warn("Could not read {}: {}", SETTINGS_FILE, e.message)
            null
        } ?: return JoinPolicy()
        return try {
            val root = JsonParser.parseString(String(bytes, Charsets.UTF_8)).asJsonObject
            val defaults = JoinPolicy()
            fun bool(key: String, default: Boolean): Boolean =
                root.get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isBoolean }?.asBoolean ?: default
            JoinPolicy(
                onlineMode = bool("onlineMode", defaults.onlineMode),
                passwordsEnabled = bool("passwordsEnabled", defaults.passwordsEnabled),
                skins = SkinSettings(
                    skinsEnabled = bool("skinsEnabled", defaults.skins.skinsEnabled),
                    autoSkins = bool("autoSkins", defaults.skins.autoSkins),
                    customSkinCommands = bool("customSkinCommands", defaults.skins.customSkinCommands),
                ),
            )
        } catch (e: Exception) {
            Hopline.LOG.warn("Unreadable {}: {}", SETTINGS_FILE, e.message)
            JoinPolicy()
        }
    }

    private fun writeSettings(store: PlayerDataStore, policy: JoinPolicy) {
        val obj = JsonObject()
        obj.addProperty("onlineMode", policy.onlineMode)
        obj.addProperty("passwordsEnabled", policy.passwordsEnabled)
        obj.addProperty("skinsEnabled", policy.skins.skinsEnabled)
        obj.addProperty("autoSkins", policy.skins.autoSkins)
        obj.addProperty("customSkinCommands", policy.skins.customSkinCommands)
        val bytes = obj.toString().toByteArray(Charsets.UTF_8)
        for (attempt in 0 until MAX_WRITE_ATTEMPTS) {
            try {
                val etag = store.readSmall(SETTINGS_FILE)?.etag
                when (store.writeIfMatch(SETTINGS_FILE, bytes, etag)) {
                    is PlayerDataStore.Write.Ok -> return
                    is PlayerDataStore.Write.Conflict -> continue
                }
            } catch (e: Exception) {
                Hopline.LOG.warn("Could not save {}: {}", SETTINGS_FILE, e.message)
                return
            }
        }
        Hopline.LOG.warn("Could not save {} after {} attempts", SETTINGS_FILE, MAX_WRITE_ATTEMPTS)
    }
}
