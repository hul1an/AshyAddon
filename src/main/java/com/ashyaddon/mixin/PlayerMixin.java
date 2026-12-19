package com.ashyaddon.mixin;

import com.ashyaddon.features.movement.KeepSprint;
import com.ashyaddon.utils.blink.TickBlink;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Player.class)
public abstract class PlayerMixin {

    @WrapOperation(method = "causeExtraKnockback", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/player/Player;setSprinting(Z)V"))
    private void ashy$keepSprint(Player self, boolean sprinting, Operation<Void> original) {
        if (!sprinting && KeepSprint.keeps(self)) return;
        original.call(self, sprinting);
    }

    @WrapOperation(method = "causeExtraKnockback", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/phys/Vec3;multiply(DDD)Lnet/minecraft/world/phys/Vec3;"))
    private Vec3 ashy$keepMomentum(Vec3 motion, double x, double y, double z, Operation<Vec3> original) {
        return KeepSprint.keeps((Player) (Object) this) ? motion : original.call(motion, x, y, z);
    }

    @Inject(method = "travel", at = @At("HEAD"), cancellable = true)
    private void ashy$blinkStand(Vec3 input, CallbackInfo ci) {
        if ((Object) this instanceof LocalPlayer self && TickBlink.holdsTravel(self)) ci.cancel();
    }
}
