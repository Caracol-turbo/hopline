package dev.hopline.forge.mixin;

import dev.hopline.forge.HoplineForgeAuth;
import net.minecraft.network.protocol.game.ServerboundSignUpdatePacket;
import net.minecraft.network.protocol.game.ServerboundEditBookPacket;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerAbilitiesPacket;
import net.minecraft.network.protocol.game.ServerboundPickItemPacket;
import net.minecraft.network.protocol.game.ServerboundRenameItemPacket;
import net.minecraft.network.protocol.game.ServerboundSelectTradePacket;
import net.minecraft.network.protocol.game.ServerboundTeleportToEntityPacket;
import net.minecraft.network.protocol.game.ServerboundPaddleBoatPacket;
import net.minecraft.network.protocol.game.ServerboundCustomPayloadPacket;
import net.minecraft.network.protocol.game.ServerboundChatCommandPacket;
import net.minecraft.network.protocol.game.ServerboundChatPacket;
import net.minecraft.network.protocol.game.ServerboundContainerButtonClickPacket;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundMoveVehiclePacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.network.protocol.game.ServerboundPlaceRecipePacket;
import net.minecraft.network.protocol.game.ServerboundSetCreativeModeSlotPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Freezes a guest that has not answered the password challenge yet (see HoplineForgeAuth): Forge
 * 1.20.1 has no configuration phase, so the guest is already spawned when the challenge arrives.
 * Movement, interaction, chat and commands are ignored until they answer or get kicked on timeout
 * — the closest equivalent to the pre-spawn block the newer loaders get for free. The guest's
 * password screen is modal, so nothing but these packet handlers could act on the world anyway;
 * this makes the freeze server-enforced instead of client-honored.
 */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class AuthFreezeMixin {

    private boolean hopline$frozen() {
        return HoplineForgeAuth.isPending(((ServerGamePacketListenerImpl) (Object) this).player);
    }

    @Inject(method = "handleMovePlayer", at = @At("HEAD"), cancellable = true)
    private void hopline$freezeMove(ServerboundMovePlayerPacket packet, CallbackInfo ci) {
        if (hopline$frozen()) ci.cancel();
    }

    @Inject(method = "handleMoveVehicle", at = @At("HEAD"), cancellable = true)
    private void hopline$freezeMoveVehicle(ServerboundMoveVehiclePacket packet, CallbackInfo ci) {
        if (hopline$frozen()) ci.cancel();
    }

    @Inject(method = "handlePlayerAction", at = @At("HEAD"), cancellable = true)
    private void hopline$freezePlayerAction(ServerboundPlayerActionPacket packet, CallbackInfo ci) {
        if (hopline$frozen()) ci.cancel();
    }

    @Inject(method = "handleUseItemOn", at = @At("HEAD"), cancellable = true)
    private void hopline$freezeUseItemOn(ServerboundUseItemOnPacket packet, CallbackInfo ci) {
        if (hopline$frozen()) ci.cancel();
    }

    @Inject(method = "handleUseItem", at = @At("HEAD"), cancellable = true)
    private void hopline$freezeUseItem(ServerboundUseItemPacket packet, CallbackInfo ci) {
        if (hopline$frozen()) ci.cancel();
    }

    @Inject(method = "handleInteract", at = @At("HEAD"), cancellable = true)
    private void hopline$freezeInteract(ServerboundInteractPacket packet, CallbackInfo ci) {
        if (hopline$frozen()) ci.cancel();
    }

    @Inject(method = "handleChat", at = @At("HEAD"), cancellable = true)
    private void hopline$freezeChat(ServerboundChatPacket packet, CallbackInfo ci) {
        if (hopline$frozen()) ci.cancel();
    }

    @Inject(method = "handleChatCommand", at = @At("HEAD"), cancellable = true)
    private void hopline$freezeChatCommand(ServerboundChatCommandPacket packet, CallbackInfo ci) {
        if (hopline$frozen()) ci.cancel();
    }

    @Inject(method = "handlePlayerCommand", at = @At("HEAD"), cancellable = true)
    private void hopline$freezePlayerCommand(ServerboundPlayerCommandPacket packet, CallbackInfo ci) {
        if (hopline$frozen()) ci.cancel();
    }

    @Inject(method = "handleContainerClick", at = @At("HEAD"), cancellable = true)
    private void hopline$freezeContainerClick(ServerboundContainerClickPacket packet, CallbackInfo ci) {
        if (hopline$frozen()) ci.cancel();
    }

    @Inject(method = "handlePlaceRecipe", at = @At("HEAD"), cancellable = true)
    private void hopline$freezePlaceRecipe(ServerboundPlaceRecipePacket packet, CallbackInfo ci) {
        if (hopline$frozen()) ci.cancel();
    }

    @Inject(method = "handleContainerButtonClick", at = @At("HEAD"), cancellable = true)
    private void hopline$freezeContainerButtonClick(ServerboundContainerButtonClickPacket packet, CallbackInfo ci) {
        if (hopline$frozen()) ci.cancel();
    }

    @Inject(method = "handleSetCreativeModeSlot", at = @At("HEAD"), cancellable = true)
    private void hopline$freezeSetCreativeModeSlot(ServerboundSetCreativeModeSlotPacket packet, CallbackInfo ci) {
        if (hopline$frozen()) ci.cancel();
    }

    @Inject(method = "handleSignUpdate", at = @At("HEAD"), cancellable = true)
    private void hopline$freezeSignUpdate(ServerboundSignUpdatePacket packet, CallbackInfo ci) {
        if (hopline$frozen()) ci.cancel();
    }

    @Inject(method = "handleEditBook", at = @At("HEAD"), cancellable = true)
    private void hopline$freezeEditBook(ServerboundEditBookPacket packet, CallbackInfo ci) {
        if (hopline$frozen()) ci.cancel();
    }

    @Inject(method = "handleClientCommand", at = @At("HEAD"), cancellable = true)
    private void hopline$freezeClientCommand(ServerboundClientCommandPacket packet, CallbackInfo ci) {
        if (hopline$frozen()) ci.cancel();
    }

    @Inject(method = "handlePlayerAbilities", at = @At("HEAD"), cancellable = true)
    private void hopline$freezePlayerAbilities(ServerboundPlayerAbilitiesPacket packet, CallbackInfo ci) {
        if (hopline$frozen()) ci.cancel();
    }

    @Inject(method = "handlePickItem", at = @At("HEAD"), cancellable = true)
    private void hopline$freezePickItem(ServerboundPickItemPacket packet, CallbackInfo ci) {
        if (hopline$frozen()) ci.cancel();
    }

    @Inject(method = "handleRenameItem", at = @At("HEAD"), cancellable = true)
    private void hopline$freezeRenameItem(ServerboundRenameItemPacket packet, CallbackInfo ci) {
        if (hopline$frozen()) ci.cancel();
    }

    @Inject(method = "handleSelectTrade", at = @At("HEAD"), cancellable = true)
    private void hopline$freezeSelectTrade(ServerboundSelectTradePacket packet, CallbackInfo ci) {
        if (hopline$frozen()) ci.cancel();
    }

    @Inject(method = "handleTeleportToEntityPacket", at = @At("HEAD"), cancellable = true)
    private void hopline$freezeTeleportToEntityPacket(ServerboundTeleportToEntityPacket packet, CallbackInfo ci) {
        if (hopline$frozen()) ci.cancel();
    }

    @Inject(method = "handlePaddleBoat", at = @At("HEAD"), cancellable = true)
    private void hopline$freezePaddleBoat(ServerboundPaddleBoatPacket packet, CallbackInfo ci) {
        if (hopline$frozen()) ci.cancel();
    }

    /**
     * Other mods' C2S packets would let a frozen guest act through them. Only the channels the
     * password answer and Forge's own handshake travel on stay open.
     */
    @Inject(method = "handleCustomPayload", at = @At("HEAD"), cancellable = true)
    private void hopline$freezeCustomPayload(ServerboundCustomPayloadPacket packet, CallbackInfo ci) {
        if (!hopline$frozen()) return;
        String namespace = ((net.minecraftforge.network.ICustomPacket<?>) packet).getName().getNamespace();
        if (!namespace.equals("hopline") && !namespace.equals("forge") && !namespace.equals("fml") && !namespace.equals("minecraft")) ci.cancel();
    }
}
