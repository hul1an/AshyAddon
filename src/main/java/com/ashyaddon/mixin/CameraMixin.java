package com.ashyaddon.mixin;

import com.ashyaddon.utils.Freecam;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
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
        if (Freecam.active()) cir.setReturnValue(true);
    }
}
