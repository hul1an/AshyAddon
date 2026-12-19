package com.ashyaddon.mixin;

import com.ashyaddon.events.AshyEvents;
import com.ashyaddon.features.movement.NoPushOutOfBlocks;
import com.ashyaddon.utils.SilentAim;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LocalPlayer.class)
public abstract class LocalPlayerMixin {

    // here and not in KeyboardInput, since other mods can give the player an input of their own
    @Inject(method = "aiStep", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/ClientInput;tick()V", shift = At.Shift.AFTER))
    private void ashy$input(CallbackInfo ci) {
        AshyEvents.input(((LocalPlayer) (Object) this).input);
    }

    @Inject(method = "sendPosition", at = @At("HEAD"), cancellable = true)
    private void ashy$preMotion(CallbackInfo ci) {
        if (AshyEvents.preMotion()) ci.cancel();
    }

    @Inject(method = "sendPosition", at = @At("TAIL"))
    private void ashy$postMotion(CallbackInfo ci) {
        AshyEvents.postMotion();
    }

    @ModifyExpressionValue(method = "sendPosition", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;getYRot()F"))
    private float ashy$sentYaw(float yaw) {
        return SilentAim.sendYaw((LocalPlayer) (Object) this, yaw);
    }

    @ModifyExpressionValue(method = "sendPosition", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;getXRot()F"))
    private float ashy$sentPitch(float pitch) {
        return SilentAim.sendPitch((LocalPlayer) (Object) this, pitch);
    }

    @Inject(method = "moveTowardsClosestSpace", at = @At("HEAD"), cancellable = true)
    private void ashy$noPush(double x, double z, CallbackInfo ci) {
        if (NoPushOutOfBlocks.INSTANCE.getEnabled()) ci.cancel();
    }
}
