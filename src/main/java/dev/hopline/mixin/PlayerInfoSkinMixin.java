package dev.hopline.mixin;

import dev.hopline.skins.SkinCache;
import net.minecraft.client.multiplayer.PlayerInfo;
//? if >=1.21.9 {
/*import net.minecraft.world.entity.player.PlayerSkin;
*///?} else if >=1.20.5 {
import net.minecraft.client.resources.PlayerSkin;
//?}
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(PlayerInfo.class)
public abstract class PlayerInfoSkinMixin {

    //? if >=1.20.5 {
    @Inject(method = "getSkin", at = @At("HEAD"), cancellable = true)
    private void hopline$skinOverride(CallbackInfoReturnable<PlayerSkin> cir) {
        PlayerSkin skin = SkinCache.INSTANCE.skinFor(((PlayerInfo) (Object) this).getProfile()./*? if >=1.21.9 {*//*id()*//*?} else {*/getId()/*?}*/);
        if (skin != null) {
            cir.setReturnValue(skin);
        }
    }
    //?} else {
    /*// Before 1.20.2 a player's skin is a texture plus a model name, asked for separately.
    @Inject(method = "getSkinLocation", at = @At("HEAD"), cancellable = true)
    private void hopline$skinTexture(CallbackInfoReturnable<net.minecraft.resources.ResourceLocation> cir) {
        dev.hopline.skins.SkinEntry skin = SkinCache.INSTANCE.skinFor(((PlayerInfo) (Object) this).getProfile().getId());
        if (skin != null) cir.setReturnValue(skin.getTexture());
    }

    @Inject(method = "getModelName", at = @At("HEAD"), cancellable = true)
    private void hopline$skinModel(CallbackInfoReturnable<String> cir) {
        dev.hopline.skins.SkinEntry skin = SkinCache.INSTANCE.skinFor(((PlayerInfo) (Object) this).getProfile().getId());
        if (skin != null) cir.setReturnValue(skin.getSlim() ? "slim" : "default");
    }
    *///?}
}
