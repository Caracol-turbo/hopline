package dev.hopline.mixin;

import dev.hopline.client.InviteFields;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.ServerStatusPinger;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.net.UnknownHostException;

@Mixin(ServerStatusPinger.class)
public abstract class ServerStatusPingerMixin {

    @Inject(
        //? if >=1.21.9 {
        /*method = "pingServer(Lnet/minecraft/client/multiplayer/ServerData;Ljava/lang/Runnable;Ljava/lang/Runnable;Lnet/minecraft/server/network/EventLoopGroupHolder;)V",
        *///?} else if >=1.20.5 {
        method = "pingServer(Lnet/minecraft/client/multiplayer/ServerData;Ljava/lang/Runnable;Ljava/lang/Runnable;)V",
        //?} else
        /*method = "pingServer(Lnet/minecraft/client/multiplayer/ServerData;Ljava/lang/Runnable;)V",*/
        at = @At("HEAD"),
        cancellable = true
    )
    //? if >=1.21.9 {
    /*private void hopline$pingServer(ServerData data, Runnable onPing, Runnable onDone, net.minecraft.server.network.EventLoopGroupHolder loops, CallbackInfo ci)
    *///?} else if >=1.20.5 {
    private void hopline$pingServer(ServerData data, Runnable onPing, Runnable onDone, CallbackInfo ci)
    //?} else
    /*private void hopline$pingServer(ServerData data, Runnable onPing, CallbackInfo ci)*/
        throws UnknownHostException {
        if (InviteFields.isInvite(data.ip)) {
            //? if >=1.20.5 {
            data.setState(ServerData.State.PINGING);
            InviteFields.ping(data, () -> {
                onPing.run();
                onDone.run();
            });
            //?} else
            /*InviteFields.ping(data, onPing);*/
            ci.cancel();
        }
    }
}
