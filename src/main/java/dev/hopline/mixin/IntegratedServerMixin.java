package dev.hopline.mixin;

import dev.hopline.client.HoplineClient;
import net.minecraft.client.server.IntegratedServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(IntegratedServer.class)
public abstract class IntegratedServerMixin {

    @Inject(method = "<init>", at = @At("TAIL"))
    private void hopline$onCreated(CallbackInfo ci) {
        HoplineClient.onIntegratedServerCreated((IntegratedServer) (Object) this);
    }
}
