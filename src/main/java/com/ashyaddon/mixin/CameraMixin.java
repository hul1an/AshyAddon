package com.ashyaddon.mixin;

import com.ashyaddon.features.variants.AshyCamera;
import com.ashyaddon.utils.Freecam;
import com.ashyaddon.utils.Freelook;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.Camera;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Camera.class)
public abstract class CameraMixin {

    @Shadow
    protected abstract void setPosition(Vec3 position);

    @Shadow
    protected abstract void setRotation(float yaw, float pitch);

    @Inject(method = "update", at = @At("TAIL"))
    private void ashy$freecam(CallbackInfo ci) {
        if (!Freecam.active()) return;
        Freecam.advance(Minecraft.getInstance().getDeltaTracker().getRealtimeDeltaTicks());
        setPosition(new Vec3(Freecam.x(), Freecam.y(), Freecam.z()));
        setRotation(Freecam.yaw(), Freecam.pitch());
    }

    // a detached camera makes the level draw the player's own body
    @Inject(method = "isDetached", at = @At("RETURN"), cancellable = true)
    private void ashy$freecamDetached(CallbackInfoReturnable<Boolean> cir) {
        if (Freecam.active() || Freelook.active()) cir.setReturnValue(true);
    }

    // freelook pulls the camera out to third person even from first person
    @ModifyExpressionValue(method = "alignWithEntity", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/CameraType;isFirstPerson()Z"))
    private boolean ashy$freelookThirdPerson(boolean firstPerson) {
        return firstPerson && !Freelook.active();
    }

    @WrapOperation(method = "alignWithEntity", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;setRotation(FF)V"))
    private void ashy$freelookRotation(Camera camera, float yaw, float pitch, Operation<Void> original) {
        if (Freelook.active()) original.call(camera, Freelook.yaw(), Freelook.pitch());
        else original.call(camera, yaw, pitch);
    }

    @ModifyArg(method = "alignWithEntity", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;getMaxZoom(F)F"), index = 0)
    private float ashy$distance(float wanted) {
        return AshyCamera.zoom(wanted);
    }

    @Inject(method = "getMaxZoom", at = @At("HEAD"), cancellable = true)
    private void ashy$clip(float wanted, CallbackInfoReturnable<Float> cir) {
        if (AshyCamera.clips()) cir.setReturnValue(wanted);
    }
}
