package dev.hopline.mixin;

import dev.hopline.client.HoplineClient;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
public abstract class ClientTickMixin {

    @Inject(method = "tick()V", at = @At("TAIL"))
    private void hopline$onClientTick(CallbackInfo ci) {
        HoplineClient.tick(net.minecraft.client.Minecraft.getInstance());
    }
}
