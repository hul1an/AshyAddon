package com.ashyaddon.mixin;

import com.ashyaddon.features.render.PlayerEsp;
import com.ashyaddon.utils.SilentAim;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LivingEntityRenderer.class)
public abstract class LivingEntityRendererMixin {

    @Inject(method = "extractRenderState(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;F)V", at = @At("TAIL"))
    private void ashy$sentRotation(LivingEntity entity, LivingEntityRenderState state, float partialTick, CallbackInfo ci) {
        if (entity == Minecraft.getInstance().player) SilentAim.shape(state, entity.getViewYRot(partialTick), entity.getViewXRot(partialTick));
    }

    @ModifyReturnValue(method = "getModelTint", at = @At("RETURN"))
    private int ashy$espTint(int tint, LivingEntityRenderState state) {
        return PlayerEsp.tint(state, tint);
    }
}
