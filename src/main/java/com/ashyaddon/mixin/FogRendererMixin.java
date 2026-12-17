package com.ashyaddon.mixin;

import com.ashyaddon.features.render.QolVisuals;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.client.renderer.fog.FogRenderer;
import net.minecraft.world.level.material.FogType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(FogRenderer.class)
public abstract class FogRendererMixin {

    // pushes the atmospheric fog out of sight; water, lava and snow fog stay
    @Inject(method = "setupFog", at = @At("RETURN"))
    private void ashy$noFog(Camera camera, int renderDistance, DeltaTracker deltaTracker, float darken, ClientLevel level, CallbackInfoReturnable<FogData> cir) {
        if (!QolVisuals.hidesFog() || camera.getFluidInCamera() != FogType.NONE) return;
        FogData data = cir.getReturnValue();
        data.environmentalStart = Float.MAX_VALUE;
        data.environmentalEnd = Float.MAX_VALUE;
    }
}
