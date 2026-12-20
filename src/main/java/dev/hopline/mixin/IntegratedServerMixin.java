package dev.hopline.mixin;

import dev.hopline.client.HoplineClient;
import net.minecraft.client.server.IntegratedServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(IntegratedServer.class)
public abstract class IntegratedServerMixin {

    @Inject(method = "<init>", at = @At("TAIL"))
    private void hopline$onCreated(CallbackInfo ci) {
        HoplineClient.onIntegratedServerCreated((IntegratedServer) (Object) this);
    }

    @Inject(method = "initServer", at = @At("RETURN"))
    private void hopline$afterInit(CallbackInfoReturnable<Boolean> cir) {
        if (Boolean.TRUE.equals(cir.getReturnValue())) {
            HoplineClient.onIntegratedServerStarted((IntegratedServer) (Object) this);
        }
    }

    /** Runs after stopServer() returns, when vanilla has already sent the players their disconnect. */
    @Inject(method = "stopServer", at = @At("RETURN"))
    private void hopline$afterStopServer(CallbackInfo ci) {
        HoplineClient.onIntegratedServerStopped((IntegratedServer) (Object) this);
    }
}
