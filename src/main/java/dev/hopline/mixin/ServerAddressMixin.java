package dev.hopline.mixin;

import dev.hopline.client.InviteFields;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * An invite server entry's "address" is an invite (a secret). Vanilla logs unparseable addresses
 * ("Failed to parse URL ..."), and menu mods (Dreams Menu, etc.) parse every entry's address; answer
 * for invites here so the invite never reaches the log.
 */
@Mixin(ServerAddress.class)
public abstract class ServerAddressMixin {
    @Inject(method = "parseString", at = @At("HEAD"), cancellable = true)
    private static void hopline$noInviteParse(String text, CallbackInfoReturnable<ServerAddress> cir) {
        if (InviteFields.isInvite(text)) cir.setReturnValue(dev.hopline.compat.Compat.serverAddress("hopline.invalid", 25565));
    }

    /** Server-add screens of menu mods validate the address; an invite is a valid invite entry. */
    @Inject(method = "isValidAddress", at = @At("HEAD"), cancellable = true)
    private static void hopline$inviteIsValid(String text, CallbackInfoReturnable<Boolean> cir) {
        if (InviteFields.isInvite(text)) cir.setReturnValue(true);
    }
}
