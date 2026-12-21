package dev.hopline.compat

import net.minecraft.network.FriendlyByteBuf
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerPlayer
import java.util.concurrent.ConcurrentHashMap

/**
 * S2C payload senders per payload id, installed by loader entrypoints. Forge 1.20.1 does not route
 * raw custom payload packets to mods, so its entrypoints register a sender here that writes the
 * payload over a SimpleChannel instead; the other loaders leave the map empty and never call
 * [send] (their [sendCustomPayload] goes through the vanilla packet directly).
 *
 * [send] returns false when no sender is installed for [id] — callers treat that as "nothing to
 * route" (e.g. a dedicated server, where no loader layer is active), not as an error.
 */
object PayloadRoutes {
    fun interface Sender {
        fun send(player: ServerPlayer, payload: Any, write: (FriendlyByteBuf) -> Unit)
    }

    private val senders = ConcurrentHashMap<ResourceLocation, Sender>()

    @JvmStatic
    fun register(id: ResourceLocation, sender: Sender) {
        senders[id] = sender
    }

    @JvmStatic
    fun send(player: ServerPlayer, id: ResourceLocation, payload: Any, write: (FriendlyByteBuf) -> Unit): Boolean {
        val sender = senders[id] ?: return false
        sender.send(player, payload, write)
        return true
    }
}