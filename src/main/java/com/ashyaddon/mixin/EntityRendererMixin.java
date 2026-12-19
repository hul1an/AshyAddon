package com.ashyaddon.mixin;

import com.ashyaddon.features.render.PlayerEsp;
import com.ashyaddon.features.render.QolVisuals;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(EntityRenderer.class)
public abstract class EntityRendererMixin<T extends Entity, S extends EntityRenderState> {

    // living renderers replace shouldShowName outright, so the range is applied to the extracted tag instead
    @Inject(method = "extractRenderState", at = @At("TAIL"))
    private void ashy$qolVisuals(T entity, S state, float partialTick, CallbackInfo ci) {
        if (QolVisuals.hidesEntityFire()) state.displayFireAnimation = false;
        if (state.nameTag != null && state.distanceToCameraSq > QolVisuals.nameTagRangeSq()) state.nameTag = null;
        PlayerEsp.extract(entity, state);
    }
}
