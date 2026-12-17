package com.ashyaddon.mixin;

import com.ashyaddon.features.render.QolVisuals;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
public abstract class GameRendererMixin {

    @Inject(method = "bobHurt", at = @At("HEAD"), cancellable = true)
    private void ashy$noDamageTilt(CameraRenderState camera, PoseStack poseStack, CallbackInfo ci) {
        if (QolVisuals.hidesDamageTilt()) ci.cancel();
    }
}
