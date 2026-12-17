package com.ashyaddon.mixin;

import com.ashyaddon.features.variants.AshyCamera;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.ScrollWheelHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(MouseHandler.class)
public abstract class MouseHandlerMixin {

    // the scroll wheel zooms the camera instead of changing the hotbar slot when the camera wants it
    @WrapOperation(method = "onScroll", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/ScrollWheelHandler;getNextScrollWheelSelection(DII)I"))
    private int ashy$cameraScroll(double notches, int selected, int size, Operation<Integer> original) {
        return AshyCamera.scroll(notches) ? selected : original.call(notches, selected, size);
    }
}
