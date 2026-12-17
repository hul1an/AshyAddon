package com.ashyaddon.mixin;

import com.ashyaddon.features.render.QolVisuals;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.ScreenEffectRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ScreenEffectRenderer.class)
public abstract class ScreenEffectRendererMixin {

    @Inject(method = "submitFire", at = @At("HEAD"), cancellable = true)
    private static void ashy$hideFire(PoseStack poseStack, SubmitNodeCollector collector, TextureAtlasSprite sprite, CallbackInfo ci) {
        if (QolVisuals.hidesFireOverlay()) ci.cancel();
    }

    // the texture of the block your head is in, drawn over the screen
    @Inject(method = "submitBlockSprite", at = @At("HEAD"), cancellable = true)
    private static void ashy$seeOutOfBlocks(Identifier texture, float a, float b, float c, float d, PoseStack poseStack, SubmitNodeCollector collector, int light, CallbackInfo ci) {
        if (QolVisuals.seesOutOfBlocks()) ci.cancel();
    }
}
