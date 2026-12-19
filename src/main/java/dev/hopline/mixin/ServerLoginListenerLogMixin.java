package dev.hopline.mixin;

import net.minecraft.server.network.ServerLoginPacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
//? if <1.20.2 {
import dev.hopline.util.LogSafe;
import net.minecraft.network.Connection;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.net.SocketAddress;
//?}

/**
 * Before 1.20.2 Connection has no getLoggableAddress(): the login listener's getUserName()
 * builds "&lt;name&gt; (&lt;remote address&gt;)" itself, and vanilla prints it in the
 * "lost connection" log line. Rewrite the address part with LogSafe.
 */
@Mixin(ServerLoginPacketListenerImpl.class)
public abstract class ServerLoginListenerLogMixin {

    //? if <1.20.2 {
    @Shadow
    @Final
    private Connection connection;

    @Inject(method = "getUserName()Ljava/lang/String;", at = @At("RETURN"), cancellable = true)
    private void hopline$maskUserName(CallbackInfoReturnable<String> cir) {
        String original = cir.getReturnValue();
        if (original == null || this.connection == null) {
            return;
        }
        SocketAddress remote = this.connection.getRemoteAddress();
        if (remote == null) {
            return;
        }
        String raw = remote.toString();
        String masked = LogSafe.addr(remote);
        if (!raw.equals(masked) && original.contains(raw)) {
            cir.setReturnValue(original.replace(raw, masked));
        }
    }
    //?}
}
