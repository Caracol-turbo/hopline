package dev.hopline.mixin;

import dev.hopline.players.PlayerHooks;
import dev.hopline.skins.SkinService;
import net.minecraft.network.Connection;
import net.minecraft.server.level.ServerPlayer;
//? if >=1.20.5
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PlayerList.class)
public abstract class PlayerListMixin {

    @Inject(method = "placeNewPlayer", at = @At("TAIL"))
    //? if >=1.20.5 {
    private void hopline$onPlayerJoin(Connection connection, ServerPlayer player, CommonListenerCookie cookie, CallbackInfo ci) {
    //?} else
    /*private void hopline$onPlayerJoin(Connection connection, ServerPlayer player, CallbackInfo ci) {*/
        SkinService.onJoinStatic(player);
        PlayerHooks.getOnPlayerJoined().invoke(player);
    }
}
