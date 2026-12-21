package dev.hopline.forge;

import dev.hopline.Hopline;

import dev.hopline.client.HoplineClient;
import dev.hopline.client.settings.HoplineSettings;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.Commands;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterClientCommandsEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.loading.FMLEnvironment;

@Mod(Hopline.MOD_ID)
public class HoplineForge {
    public HoplineForge() {
        // Hopline is a client-side mod (the world is hosted by an integrated server): on a
        // dedicated server it stays inert.
        if (FMLEnvironment.dist != Dist.CLIENT) return;

        Hopline.setModList(() -> ModList.get().getMods().stream()
            .map(mod -> mod.getModId() + "@" + mod.getVersion())
            .toList());
        Hopline.init("forge");
        HoplineForgeAuth.register();
        HoplineClient.init();
        MinecraftForge.EVENT_BUS.addListener(this::onRegisterClientCommands);
        MinecraftForge.EVENT_BUS.addListener((RegisterCommandsEvent event) -> {
            dev.hopline.commands.PingCommand.INSTANCE.register(event.getDispatcher());
            dev.hopline.skins.SkinCommand.INSTANCE.register(event.getDispatcher());
        });
    }

    private void onRegisterClientCommands(RegisterClientCommandsEvent event) {
        event.getDispatcher().register(
            Commands.literal("hopline")
                .then(Commands.literal("invite").executes(ctx -> {
                    // After the chat screen has closed, or it would close the invite screen.
                    Minecraft mc = Minecraft.getInstance();
                    HoplineClient.openNextTick(() -> HoplineClient.invite(mc));
                    return 1;
                }))
                .then(Commands.literal("settings").executes(ctx -> {
                    // After the chat screen has closed, or it would close the settings screen.
                    HoplineClient.openNextTick(() -> HoplineSettings.open(null));
                    return 1;
                }))
                .then(Commands.literal("hint").then(Commands.literal("off").then(Commands.argument("type", com.mojang.brigadier.arguments.StringArgumentType.word()).executes(ctx -> {
                    dev.hopline.client.RouteHints.turnOff(Minecraft.getInstance(), com.mojang.brigadier.arguments.StringArgumentType.getString(ctx, "type"));
                    return 1;
                }))))
        );
    }
}