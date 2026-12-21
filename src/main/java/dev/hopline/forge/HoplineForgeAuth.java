package dev.hopline.forge;

import com.mojang.authlib.GameProfile;

import dev.hopline.Hopline;
import dev.hopline.auth.AuthAnswerPayload;
import dev.hopline.auth.AuthChallengePayload;
import dev.hopline.auth.AuthClient;
import dev.hopline.auth.AuthHost;
import dev.hopline.compat.Compat;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.PacketDistributor;

/**
 * Player-password check. Forge 1.20.1 has no configuration phase and no login query API, so the
 * challenge travels as a play-phase payload right after the guest logs in: their client shows the
 * password screen (AuthClient) and answers; without a valid answer the server kicks them, also on
 * timeout. Until then {@link AuthFreezeMixin} freezes the guest (no movement, interaction, chat or
 * commands), the closest equivalent to the pre-spawn block the newer loaders get for free.
 * Same conversation as the configuration-phase check on newer versions (see AUTH_NET_SPEC.md).
 *
 * Known limit of the play-phase check: while the challenge is open the guest is already in the
 * world, so their client receives chunks and chat and others see them join. They cannot act or
 * be hurt (LivingAttackEvent below) until they answer.
 */
public final class HoplineForgeAuth {
    private HoplineForgeAuth() {}

    private static final long TIMEOUT_MILLIS = 60_000;

    /** Guests that got a challenge and have not answered (or been kicked) yet, with their timeout. */
    private static final Map<UUID, ScheduledFuture<?>> PENDING = new ConcurrentHashMap<>();

    private static final ScheduledExecutorService TIMEOUTS =
        Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "Hopline-Auth-Timeout");
            thread.setDaemon(true);
            return thread;
        });

    static void register() {
        HoplineForgeNet.register();
        MinecraftForge.EVENT_BUS.addListener(HoplineForgeAuth::onPlayerLoggedIn);
        MinecraftForge.EVENT_BUS.addListener(HoplineForgeAuth::onPlayerLoggedOut);
        MinecraftForge.EVENT_BUS.addListener(HoplineForgeAuth::onLivingAttack);
        MinecraftForge.EVENT_BUS.addListener(HoplineForgeAuth::onClientTick);
    }

    /**
     * Challenge received but not shown yet. It arrives while the guest's client is still on the
     * level-loading screen, which closes whatever screen is open once the world is ready, so the
     * password screen would vanish with it: it opens once the guest is in the world instead.
     */
    private static final AtomicReference<AuthChallengePayload> RECEIVED = new AtomicReference<>();

    private static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END || RECEIVED.get() == null) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.getConnection() == null) {
            RECEIVED.set(null); // disconnected before it could be shown
            return;
        }
        if (mc.player == null || mc.screen instanceof net.minecraft.client.gui.screens.ReceivingLevelScreen) return;
        AuthChallengePayload challenge = RECEIVED.getAndSet(null);
        if (challenge == null) return;
        AuthClient.INSTANCE.onChallenge(challenge, answer -> {
            mc.execute(() -> HoplineForgeNet.CHANNEL.sendToServer(answer));
            return kotlin.Unit.INSTANCE;
        });
    }

    /** A frozen guest cannot defend themselves: nothing hurts them until they answer. */
    private static void onLivingAttack(LivingAttackEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && isPending(player)) event.setCanceled(true);
    }

    /** True while the guest has not answered the password challenge yet; the freeze mixin (in dev.hopline.forge.mixin, a separate package by Mixin's rules) gates on this. */
    public static boolean isPending(ServerPlayer player) {
        return PENDING.containsKey(player.getUUID());
    }

    private static void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        ServerPlayer player = (ServerPlayer) event.getEntity();
        MinecraftServer server = player.getServer();
        if (server == null) return;
        GameProfile profile = player.getGameProfile();
        // The host's own memory connection is never challenged (challengeFor returns null for it).
        AuthChallengePayload challenge = AuthHost.INSTANCE.challengeFor(server, profile, server.isSingleplayerOwner(Compat.keyOf(profile)));
        if (challenge == null) return;
        HoplineForgeNet.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), challenge);
        UUID uuid = player.getUUID();
        // Each join gets its own timeout: a task left from an earlier join must not kick this one.
        ScheduledFuture<?>[] self = new ScheduledFuture<?>[1];
        self[0] = TIMEOUTS.schedule(() -> {
            if (!PENDING.remove(uuid, self[0])) return;
            server.execute(() -> {
                ServerPlayer pending = server.getPlayerList().getPlayer(uuid);
                if (pending != null) {
                    // Resolved here, in the host's language: the guest may not have this key.
                    pending.connection.disconnect(Component.literal(Component.translatable("hopline.auth.timeout").getString()));
                }
            });
        }, TIMEOUT_MILLIS, TimeUnit.MILLISECONDS);
        clear(uuid);
        PENDING.put(uuid, self[0]);
    }

    private static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        clear(event.getEntity().getUUID());
    }

    /** Ends the pending check for this guest and cancels its timeout. */
    private static void clear(UUID uuid) {
        ScheduledFuture<?> timeout = PENDING.remove(uuid);
        if (timeout != null) timeout.cancel(false);
    }

    /** S2C: the guest's client answers with the password screen (AuthClient). */
    static void onChallenge(AuthChallengePayload challenge, Supplier<NetworkEvent.Context> context) {
        context.get().setPacketHandled(true);
        RECEIVED.set(challenge); // shown by onClientTick once the guest is in the world
    }

    /** C2S: check the answer; kick on failure. */
    static void onAnswer(AuthAnswerPayload answer, Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        ServerPlayer sender = context.getSender();
        context.setPacketHandled(true);
        context.enqueueWork(() -> {
            if (sender == null) return;
            clear(sender.getUUID());
            MinecraftServer server = sender.getServer();
            if (server == null) return;
            Component reason = AuthHost.INSTANCE.onAnswer(server, sender.getGameProfile(), answer);
            if (reason != null) sender.connection.disconnect(reason);
        });
    }
}