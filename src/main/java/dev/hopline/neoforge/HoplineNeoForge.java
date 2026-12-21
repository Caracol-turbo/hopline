package dev.hopline.neoforge;

import dev.hopline.Hopline;
import dev.hopline.client.HoplineClient;
import dev.hopline.client.settings.HoplineSettings;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.Commands;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import net.neoforged.neoforge.common.NeoForge;

@Mod(value = Hopline.MOD_ID, dist = Dist.CLIENT)
public class HoplineNeoForge {
    public HoplineNeoForge(IEventBus eventBus) {
        Hopline.setModList(() -> ModList.get().getMods().stream()
            .map(mod -> mod.getModId() + "@" + mod.getVersion())
            .toList());
        Hopline.init("neoforge");
        HoplineNeoForgeAuth.register(eventBus);
        HoplineClient.init();
        NeoForge.EVENT_BUS.addListener(this::onRegisterClientCommands);
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.RegisterCommandsEvent event) -> {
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
