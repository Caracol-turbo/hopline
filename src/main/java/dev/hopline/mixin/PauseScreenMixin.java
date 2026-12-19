package dev.hopline.mixin;

import dev.hopline.client.HoplineClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Adds "Invite friends" to the pause menu of a singleplayer world (top-left corner). */
@Mixin(PauseScreen.class)
public abstract class PauseScreenMixin extends Screen {

    @Shadow
    @Final
    private boolean showPauseMenu;

    protected PauseScreenMixin(Component title) {
        super(title);
    }

    @Inject(method = "init()V", at = @At("TAIL"))
    private void hopline$addInviteButton(CallbackInfo ci) {
        if (!showPauseMenu) return;
        Minecraft mc = Minecraft.getInstance();
        if (!HoplineClient.canInvite(mc)) return;
        addRenderableWidget(
            Button.builder(Component.translatable("hopline.invite.button"), btn -> HoplineClient.invite(mc))
                .bounds(5, 5, 110, 20)
                .tooltip(Tooltip.create(Component.translatable("hopline.invite.button_tooltip")))
                .build()
        );
    }
}
