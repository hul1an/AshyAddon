package com.ashyaddon.mixin;

import com.ashyaddon.features.render.PlayerEsp;
import com.ashyaddon.features.render.QolVisuals;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.ArmorStand;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(EntityRenderDispatcher.class)
public abstract class EntityRenderDispatcherMixin {

    @Inject(method = "shouldRender", at = @At("HEAD"), cancellable = true)
    private <E extends Entity> void ashy$armorStandRange(E entity, Frustum frustum, double camX, double camY, double camZ, float partialTick, CallbackInfoReturnable<Boolean> cir) {
        if (entity instanceof ArmorStand && entity.distanceToSqr(camX, camY, camZ) > QolVisuals.armorStandRangeSq()) cir.setReturnValue(false);
    }

    // behind a wall the whole player is submitted closer to the camera, gear included
    @WrapMethod(method = "submit")
    private <S extends EntityRenderState> void ashy$espThroughWalls(
        S state, CameraRenderState camera, double x, double y, double z, PoseStack pose, SubmitNodeCollector collector, Operation<Void> original
    ) {
        boolean through = PlayerEsp.throughWalls(state);
        if (through) PlayerEsp.pullForward(pose);
        original.call(state, camera, x, y, z, pose, collector);
        if (through) pose.popPose();
    }
}
