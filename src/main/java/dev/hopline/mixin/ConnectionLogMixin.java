package dev.hopline.mixin;

import net.minecraft.network.Connection;
import org.spongepowered.asm.mixin.Mixin;
//? if >=1.20.2 {
import dev.hopline.util.LogSafe;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.net.SocketAddress;
//?}

/**
 * Vanilla passes Connection.getLoggableAddress() to its server logs (the login
 * "lost connection" line, failed packet handling and the player join line).
 * From 1.20.2 on this is the single place where a peer address becomes a log string,
 * so mask it here.
 */
@Mixin(Connection.class)
public abstract class ConnectionLogMixin {

    //? if >=1.20.2 {
    @Inject(method = "getLoggableAddress(Z)Ljava/lang/String;", at = @At("RETURN"), cancellable = true)
    private void hopline$maskLoggableAddress(boolean logIPs, CallbackInfoReturnable<String> cir) {
        String original = cir.getReturnValue();
        if (original == null || "local".equals(original) || "IP hidden".equals(original)) {
            return;
        }
        SocketAddress remote = ((Connection) (Object) this).getRemoteAddress();
        if (remote != null) {
            cir.setReturnValue(LogSafe.addr(remote));
        }
    }
    //?}
}
