package dev.hopline.fabric;

import dev.hopline.Hopline;
import dev.hopline.client.HoplineClient;
import dev.hopline.client.settings.HoplineSettings;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;

public class HoplineFabric implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        Hopline.setModList(() -> FabricLoader.getInstance().getAllMods().stream()
            .map(mod -> mod.getMetadata().getId() + "@" + mod.getMetadata().getVersion().getFriendlyString())
            .toList());
        Hopline.init("fabric");
        HoplineFabricAuth.register();
        HoplineClient.init();
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) ->
            dispatcher.register(
                ClientCommandManager.literal("hopline")
                    .then(ClientCommandManager.literal("invite").executes(ctx -> {
                        // After the chat screen has closed, or it would close the invite screen.
                        Minecraft mc = Minecraft.getInstance();
                        HoplineClient.openNextTick(() -> HoplineClient.invite(mc));
                        return 1;
                    }))
                    .then(ClientCommandManager.literal("settings").executes(ctx -> {
                        // After the chat screen has closed, or it would close the settings screen.
                        HoplineClient.openNextTick(() -> HoplineSettings.open(null));
                        return 1;
                    }))
                    .then(ClientCommandManager.literal("hint").then(ClientCommandManager.literal("off").then(ClientCommandManager.argument("type", com.mojang.brigadier.arguments.StringArgumentType.word()).executes(ctx -> {
                        dev.hopline.client.RouteHints.turnOff(Minecraft.getInstance(), com.mojang.brigadier.arguments.StringArgumentType.getString(ctx, "type"));
                        return 1;
                    }))))
            )
        );
        net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> {
            dev.hopline.commands.PingCommand.INSTANCE.register(dispatcher);
            dev.hopline.skins.SkinCommand.INSTANCE.register(dispatcher);
        });
        //? if >=1.20.5 {
        net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry.playS2C().register(
            dev.hopline.skins.SkinPayload.TYPE, dev.hopline.skins.SkinPayload.STREAM_CODEC);
        net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.registerGlobalReceiver(
            dev.hopline.skins.SkinPayload.TYPE, (p, ctx) -> dev.hopline.skins.SkinCache.INSTANCE.apply(p));
        //?} else {
        /*net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.registerGlobalReceiver(
            dev.hopline.skins.SkinPayload.ID, (client, handler, buf, sender) -> {
                dev.hopline.skins.SkinPayload p = dev.hopline.skins.SkinPayload.read(buf);
                client.execute(() -> dev.hopline.skins.SkinCache.INSTANCE.apply(p));
            });
        *///?}
    }
}
