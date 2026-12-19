package dev.hopline.neoforge;

import com.mojang.authlib.GameProfile;
import dev.hopline.Hopline;
import dev.hopline.auth.AuthAnswerPayload;
import dev.hopline.auth.AuthChallengePayload;
import dev.hopline.auth.AuthClient;
import dev.hopline.auth.AuthHost;
import dev.hopline.compat.WireCompat;
import java.util.function.Consumer;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ConfigurationTask;
import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.network.configuration.ICustomConfigurationTask;
import net.neoforged.neoforge.network.event.RegisterConfigurationTasksEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

/** Player-password check during the configuration phase (the same conversation PermaLAN uses). */
final class HoplineNeoForgeAuth {
    private HoplineNeoForgeAuth() {}

    private record AuthTask(AuthChallengePayload challenge) implements ICustomConfigurationTask {
        static final ConfigurationTask.Type TYPE = new ConfigurationTask.Type(WireCompat.AUTH_TASK_ID);

        @Override
        public void run(Consumer<CustomPacketPayload> sender) {
            sender.accept(challenge);
        }

        @Override
        public ConfigurationTask.Type type() {
            return TYPE;
        }
    }

    static void register(IEventBus modBus) {
        modBus.addListener(HoplineNeoForgeAuth::onRegisterPayloads);
        modBus.addListener(HoplineNeoForgeAuth::onRegisterTasks);
    }

    private static void onRegisterPayloads(RegisterPayloadHandlersEvent event) {
        event.registrar(Hopline.MOD_ID).optional()
            .configurationToClient(AuthChallengePayload.TYPE, AuthChallengePayload.STREAM_CODEC, HoplineNeoForgeAuth::onChallenge)
            .configurationToServer(AuthAnswerPayload.TYPE, AuthAnswerPayload.STREAM_CODEC, HoplineNeoForgeAuth::onAnswer)
            .playToClient(dev.hopline.skins.SkinPayload.TYPE, dev.hopline.skins.SkinPayload.STREAM_CODEC, (p, ctx) -> dev.hopline.skins.SkinCache.INSTANCE.apply(p));
    }

    private static void onRegisterTasks(RegisterConfigurationTasksEvent event) {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null || !(event.getListener() instanceof ServerCommonPacketListenerImpl listener)) return;
        GameProfile profile = listener.getOwner();
        AuthChallengePayload challenge = AuthHost.INSTANCE.challengeFor(server, profile, server.isSingleplayerOwner(dev.hopline.compat.Compat.keyOf(profile)));
        if (challenge == null) return;
        if (!event.getListener().hasChannel(AuthChallengePayload.TYPE)) {
            event.getListener().disconnect(Component.literal(Component.translatable("hopline.auth.required").getString())); // resolved here: the client has no lang file yet
            return;
        }
        event.register(new AuthTask(challenge));
    }

    private static void onAnswer(AuthAnswerPayload answer, IPayloadContext context) {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null || !(context.listener() instanceof ServerCommonPacketListenerImpl listener)) return;
        Component reason = AuthHost.INSTANCE.onAnswer(server, listener.getOwner(), answer);
        if (reason == null) {
            context.finishCurrentTask(AuthTask.TYPE);
        } else {
            context.disconnect(reason);
        }
    }

    private static void onChallenge(AuthChallengePayload challenge, IPayloadContext context) {
        AuthClient.INSTANCE.onChallenge(challenge, answer -> {
            context.reply(answer);
            return kotlin.Unit.INSTANCE;
        });
    }
}
