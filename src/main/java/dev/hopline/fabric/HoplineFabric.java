package dev.hopline.fabric;

import dev.hopline.Hopline;
import dev.hopline.client.HoplineClient;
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
                        mc.execute(() -> HoplineClient.invite(mc));
                        return 1;
                    }))
            )
        );
        net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> dev.hopline.commands.PingCommand.INSTANCE.register(dispatcher));
    }
}
