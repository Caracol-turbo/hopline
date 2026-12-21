package dev.hopline.forge;

import dev.hopline.Hopline;
import dev.hopline.auth.AuthAnswerPayload;
import dev.hopline.auth.AuthChallengePayload;
import dev.hopline.compat.PayloadRoutes;
import dev.hopline.skins.SkinCache;
import dev.hopline.skins.SkinPayload;
import java.util.Optional;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

/**
 * Forge 1.20.1 has no CustomPacketPayload/StreamCodec and does not route raw custom payload
 * packets to mods, so Hopline's payloads travel over a SimpleChannel instead. Both sides run the
 * same mod, so the protocol version is fixed and the channel is registered on client and server.
 */
public final class HoplineForgeNet {
    private static final String VERSION = "1";

    static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
        dev.hopline.compat.Compat.resourceId(Hopline.MOD_ID, "main"),
        () -> VERSION,
        VERSION::equals,
        VERSION::equals);

    private HoplineForgeNet() {}

    static void register() {
        CHANNEL.registerMessage(0, AuthChallengePayload.class,
            (p, buf) -> AuthChallengePayload.write(buf, p),
            AuthChallengePayload::read,
            HoplineForgeAuth::onChallenge,
            Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(1, AuthAnswerPayload.class,
            (p, buf) -> AuthAnswerPayload.write(buf, p),
            AuthAnswerPayload::read,
            HoplineForgeAuth::onAnswer,
            Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(2, SkinPayload.class,
            SkinPayload::write,
            SkinPayload::read,
            (p, ctx) -> {
                ctx.get().enqueueWork(() -> SkinCache.INSTANCE.apply(p));
                ctx.get().setPacketHandled(true);
            },
            Optional.of(NetworkDirection.PLAY_TO_CLIENT));

        // Compat.sendCustomPayload routes through here on Forge: raw custom payload packets are
        // not routed to mods. PayloadRoutes keeps this null-safe — no sender means nothing to route.
        PayloadRoutes.register(SkinPayload.ID, (player, payload, write) ->
            CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), payload));
    }
}