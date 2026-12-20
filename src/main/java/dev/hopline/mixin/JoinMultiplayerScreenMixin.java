package dev.hopline.mixin;

import dev.hopline.Hopline;
import dev.hopline.client.InviteFields;
import dev.hopline.client.settings.HoplineSettings;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(JoinMultiplayerScreen.class)
public abstract class JoinMultiplayerScreenMixin extends Screen {
    protected JoinMultiplayerScreenMixin(Component title) { super(title); }

    @Shadow
    protected net.minecraft.client.gui.screens.multiplayer.ServerSelectionList serverSelectionList;

    @Shadow
    private net.minecraft.client.multiplayer.ServerList servers;

    @Unique
    private static long hopline$listChangedAt;

    @Inject(method = "addServerCallback(Z)V", at = @At("HEAD"), require = 0)
    private void hopline$onAddServerCallback(boolean result, CallbackInfo ci) {
        hopline$listChangedAt = System.currentTimeMillis();
    }

    @Inject(method = "editServerCallback(Z)V", at = @At("HEAD"), require = 0)
    private void hopline$onEditServerCallback(boolean result, CallbackInfo ci) {
        hopline$listChangedAt = System.currentTimeMillis();
    }

    @Inject(method = "init()V", at = @At("TAIL"))
    private void hopline$onInit(CallbackInfo ci) {
        // Show entries added by invite schemes while this screen was in the background.
        if (serverSelectionList != null && servers != null) {
            InviteFields.onServerListOpened(servers);
            serverSelectionList.updateOnlineServers(servers);
        }
        dev.hopline.join.ActiveTunnel.closeIfDisconnected(net.minecraft.client.Minecraft.getInstance().level != null);
        addRenderableWidget(
            Button.builder(Component.literal("\u2699"), btn -> HoplineSettings.open((Screen) this))
                .bounds(width - 24, 4, 20, 20)
                .tooltip(Tooltip.create(Component.translatable("hopline.settings.title")))
                .build()
        );
    }

    @Inject(method = "join(Lnet/minecraft/client/multiplayer/ServerData;)V", at = @At("HEAD"), cancellable = true)
    private void hopline$join(ServerData data, CallbackInfo ci) {
        if (InviteFields.isInvite(data.ip)) {
            if (System.currentTimeMillis() - hopline$listChangedAt < 750) {
                Hopline.LOG.info("Hopline: ignored a join that arrived right after Add/Edit Server");
                ci.cancel();
                return;
            }
            String caller = StackWalker.getInstance().walk(frames -> frames
                .filter(f -> {
                    String c = f.getClassName();
                    return !c.startsWith("dev.hopline") && !c.startsWith("java.") && !c.startsWith("org.spongepowered");
                })
                .findFirst()
                .map(f -> f.getClassName() + "." + f.getMethodName() + ":" + f.getLineNumber())
                .orElse("?"));
            Hopline.LOG.info("Hopline: join requested for an invite entry from {}", caller);
            InviteFields.join((JoinMultiplayerScreen) (Object) this, data);
            ci.cancel();
        }
    }
}
