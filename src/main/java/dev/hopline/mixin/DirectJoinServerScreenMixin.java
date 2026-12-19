package dev.hopline.mixin;

import dev.hopline.client.InviteFields;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.DirectJoinServerScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Lets "Direct Connection" accept a pasted invite code (vanilla treats it as an invalid address). */
@Mixin(DirectJoinServerScreen.class)
public abstract class DirectJoinServerScreenMixin extends net.minecraft.client.gui.screens.Screen {
    protected DirectJoinServerScreenMixin(net.minecraft.network.chat.Component title) { super(title); }

    @Inject(method = "init()V", at = @At("TAIL"))
    private void hopline$setupInviteField(CallbackInfo ci) {
        if (ipEdit != null) this.addRenderableWidget(InviteFields.setupInviteField(ipEdit, net.minecraft.client.Minecraft.getInstance().options.lastMpIp));
    }

    @Shadow @org.spongepowered.asm.mixin.Final private net.minecraft.client.gui.screens.Screen lastScreen;

    /**
     * Join straight into the invite's join flow: on 1.20.1 vanilla's own path (callback, hidden server-list
     * entry, join) never reached it, and the button did nothing.
     */
    @Inject(method = "onSelect()V", at = @At("HEAD"), cancellable = true)
    private void hopline$joinInvite(CallbackInfo ci) {
        if (ipEdit == null || !InviteFields.isInvite(ipEdit.getValue())) return;
        String invite = ipEdit.getValue().trim();
        InviteFields.join(lastScreen, dev.hopline.compat.Compat.otherServerData(java.util.Objects.requireNonNullElse(InviteFields.nameOf(invite), "Hopline"), invite));
        ci.cancel();
    }

    @Shadow private Button selectButton;
    @Shadow private EditBox ipEdit;

    @Inject(method = "updateSelectButtonStatus()V", at = @At("TAIL"))
    private void hopline$acceptInvite(CallbackInfo ci) {
        if (ipEdit != null) InviteFields.stripBeforeInvite(ipEdit);
        if (selectButton != null && ipEdit != null && InviteFields.isInvite(ipEdit.getValue())) {
            selectButton.active = true;
        }
    }
}
