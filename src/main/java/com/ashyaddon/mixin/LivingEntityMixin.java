package com.ashyaddon.mixin;

import com.ashyaddon.utils.SilentAim;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(LivingEntity.class)
public abstract class LivingEntityMixin {

    // sprint jump boost direction
    @ModifyExpressionValue(method = "jumpFromGround", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;getYRot()F"))
    private float ashy$jumpYaw(float yaw) {
        return (Object) this == Minecraft.getInstance().player ? SilentAim.moveYaw(yaw) : yaw;
    }
}
