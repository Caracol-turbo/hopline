package dev.hopline.mixin;

import dev.hopline.util.LogSafe;
//? if fabric || neoforge {
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
//?}
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.net.SocketAddress;

/**
 * Before 1.20.2 Connection has no getLoggableAddress(): PlayerList.placeNewPlayer builds the
 * address part of its "logged in" line from connection.getRemoteAddress().toString() itself,
 * which prints the guest's full IP (bug B14). Wrap that toString so the address is masked with
 * LogSafe, as ConnectionLogMixin does from 1.20.2 on. On 1.20.2+ this mixin has no injections.
 */
@Mixin(PlayerList.class)
public abstract class PlayerListLogMixin {

    //? if <1.20.2 && forge {
    /*// Forge 1.20.1 does not bundle MixinExtras, and Forge's patched placeNewPlayer builds the
    // address string via DualStackUtils.getAddressString (vanilla's getRemoteAddress().toString()
    // call is gone there), so redirect that call instead and mask the result.
    @Redirect(method = "placeNewPlayer", at = @At(value = "INVOKE",
        target = "Lnet/minecraftforge/network/DualStackUtils;getAddressString(Ljava/net/SocketAddress;)Ljava/lang/String;"))
    private String hopline$maskJoinAddress(SocketAddress address) {
        return LogSafe.addr(address);
    }
    *///?}

    //? if <1.20.2 && (fabric || neoforge) {
    /*@WrapOperation(method = "placeNewPlayer", at = @At(value = "INVOKE", target = "Ljava/lang/Object;toString()Ljava/lang/String;"))
    private String hopline$maskJoinAddress(Object address, Operation<String> original) {
        if (address instanceof SocketAddress socketAddress) {
            return LogSafe.addr(socketAddress);
        }
        return original.call(address);
    }
    *///?}
}