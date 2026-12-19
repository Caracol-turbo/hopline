package dev.hopline.mixin;

import dev.hopline.client.InviteFields;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.multiplayer.ServerData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(JoinMultiplayerScreen.class)
public abstract class JoinMultiplayerScreenMixin {

    @Shadow
    protected net.minecraft.client.gui.screens.multiplayer.ServerSelectionList serverSelectionList;

    @Shadow
    private net.minecraft.client.multiplayer.ServerList servers;

    @Inject(method = "init()V", at = @At("TAIL"))
    private void hopline$onInit(CallbackInfo ci) {
        // Show entries added by invite schemes while this screen was in the background.
        if (serverSelectionList != null && servers != null) {
            InviteFields.onServerListOpened(servers);
            serverSelectionList.updateOnlineServers(servers);
        }
        dev.hopline.join.ActiveTunnel.closeIfDisconnected(net.minecraft.client.Minecraft.getInstance().level != null);
    }

    @Inject(method = "join(Lnet/minecraft/client/multiplayer/ServerData;)V", at = @At("HEAD"), cancellable = true)
    private void hopline$join(ServerData data, CallbackInfo ci) {
        if (InviteFields.isInvite(data.ip)) {
            InviteFields.join((JoinMultiplayerScreen) (Object) this, data);
            ci.cancel();
        }
    }
}
