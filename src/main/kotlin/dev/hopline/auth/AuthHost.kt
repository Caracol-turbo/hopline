package dev.hopline.auth

import com.mojang.authlib.GameProfile
import dev.hopline.compat.nameOrNull
import dev.hopline.players.HoplineIdentity
import dev.hopline.players.PlayerHooks
import net.minecraft.network.chat.Component
import net.minecraft.server.MinecraftServer
import java.security.SecureRandom
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

object AuthHost {
    private const val NONCE_LEN = 32
    private const val PUB_LEN = 32

    private val nonces = ConcurrentHashMap<String, ByteArray>()
    private val random = SecureRandom()

    /** null = no check for this player (passwords off, not a hosted world, or the host's own memory connection). */
    fun challengeFor(server: MinecraftServer, profile: GameProfile, memoryConnection: Boolean): AuthChallengePayload? {
        if (memoryConnection) return null
        val name = profile.nameOrNull ?: return null
        if (name.isBlank()) return null
        val registry = HoplineIdentity.activeRegistry() ?: return null
        val worldKey = PlayerHooks.authContext()?.takeIf { it.passwordsEnabled }?.worldKey ?: return null

        val nonce = ByteArray(NONCE_LEN)
        random.nextBytes(nonce)
        nonces[name.lowercase(Locale.ROOT)] = nonce

        val worldName = server.worldData.levelName.ifBlank { worldKey }
        val hasPub = registry.publicKey(name) != null
        return AuthChallengePayload(worldKey, worldName, nonce, hasPub)
    }

    /** null = accepted; otherwise the disconnect reason. Registers the pub on first use (first come). */
    fun onAnswer(server: MinecraftServer, profile: GameProfile, answer: AuthAnswerPayload): Component? {
        val name = profile.name
        if (name.isNullOrBlank()) {
            return failed()
        }
        val nonce = nonces.remove(name.lowercase(Locale.ROOT))
            ?: return failed()
        if (answer.cancelled) {
            return Component.translatable("hopline.auth.required")
        }
        val registry = HoplineIdentity.activeRegistry()
            ?: return failed()
        val worldKey = PlayerHooks.authContext()?.worldKey
            ?: return failed()
        val message = AuthCore.message(worldKey, name, nonce)

        val registered = registry.publicKey(name)
        if (registered != null) {
            return if (AuthCore.verify(registered, message, answer.sig)) {
                null
            } else {
                failed()
            }
        }

        val pub = answer.pub
        if (pub == null || pub.size != PUB_LEN) {
            return failed()
        }
        if (!AuthCore.verify(pub, message, answer.sig)) {
            return failed()
        }
        registry.setPublicKey(name, pub)
        return null
    }

    /** A fresh component on every call; never share one mutable instance. */
    private fun failed(): Component = Component.translatable("hopline.auth.failed")
}
