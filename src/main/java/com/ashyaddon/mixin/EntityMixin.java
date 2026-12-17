package com.ashyaddon.mixin;

import com.ashyaddon.utils.Freecam;
import com.ashyaddon.utils.Freelook;
import com.ashyaddon.utils.SilentAim;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Entity.class)
public abstract class EntityMixin {

    // walking direction follows the sent yaw while move fix holds it
    @ModifyExpressionValue(method = "moveRelative", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;getYRot()F"))
    private float ashy$moveYaw(float yaw) {
        return (Object) this == Minecraft.getInstance().player ? SilentAim.moveYaw(yaw) : yaw;
    }

    // mouse look steers the free camera or freelook instead of the player
    @Inject(method = "turn", at = @At("HEAD"), cancellable = true)
    private void ashy$freecamTurn(double yaw, double pitch, CallbackInfo ci) {
        if ((Object) this != Minecraft.getInstance().player) return;
        if (Freecam.active()) {
            Freecam.turn((float) yaw * 0.15F, (float) pitch * 0.15F);
            ci.cancel();
        } else if (Freelook.active()) {
            Freelook.turn((float) yaw * 0.15F, (float) pitch * 0.15F);
            ci.cancel();
        }
    }
}
