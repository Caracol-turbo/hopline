package dev.hopline.mixin;

import dev.hopline.join.TunnelGuests;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
//? if >=1.20.2 {
import net.minecraft.server.network.ServerCommonPacketListenerImpl;
//?} else {
/*import net.minecraft.server.network.ServerGamePacketListenerImpl;
*///?}

/**
 * Vanilla sends a keep-alive every 15 s and disconnects ("Timed out") when the previous one is
 * still unanswered at the next check. On 1.20.1 a joining guest over a relay has several MB of
 * world data ahead of the keep-alive reply on the same ordered stream, so the reply cannot make
 * 30 s. Guests arriving on a loopback address while Hopline is hosting come through our tunnel
 * and get up to {@link TunnelGuests#keepAliveMillis} before the timeout kick.
 *
 * Only the kick is delayed: keep-alives still go out every 15 s. Stretching the send interval to
 * 60 s (as before) left a dead guest, who sends nothing else, silent for 30 s, and the server's
 * 30 s read timeout dropped it (B45).
 */
//? if >=1.20.2 {
@Mixin(ServerCommonPacketListenerImpl.class)
//?} else
/*@Mixin(ServerGamePacketListenerImpl.class)*/
public abstract class KeepAliveGraceMixin {

    //? if >=1.20.2 {
    @Shadow
    @Final
    protected Connection connection;
    //?} else {
    /*@Shadow
    @Final
    private Connection connection;
    *///?}

    @Shadow
    private long keepAliveTime;

    //? if >=1.20.2 {
    @Redirect(
        method = "keepConnectionAlive",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/server/network/ServerCommonPacketListenerImpl;disconnect(Lnet/minecraft/network/chat/Component;)V"),
        require = 0
    )
    private void hopline$graceBeforeTimeout(ServerCommonPacketListenerImpl self, Component reason) {
    //?} else {
    /*@Redirect(
        method = "tick",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/server/network/ServerGamePacketListenerImpl;disconnect(Lnet/minecraft/network/chat/Component;)V")
    )
    private void hopline$graceBeforeTimeout(ServerGamePacketListenerImpl self, Component reason) {
    *///?}
        if (hopline$isTimeout(reason)) {
            long grace = TunnelGuests.keepAliveMillis(connection.getRemoteAddress(), 15000L);
            // keepAliveTime (vanilla Util.getMillis(), i.e. nanoTime in ms) is when the unanswered keep-alive went out.
            if (grace > 15000L && System.nanoTime() / 1_000_000L - keepAliveTime < grace) return;
        }
        self.disconnect(reason);
    }

    private static boolean hopline$isTimeout(Component reason) {
        return reason.getContents() instanceof TranslatableContents contents && "disconnect.timeout".equals(contents.getKey());
    }
}
