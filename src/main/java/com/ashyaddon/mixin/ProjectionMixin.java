package com.ashyaddon.mixin;

import com.ashyaddon.features.render.AspectRatio;
import net.minecraft.client.renderer.Projection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(Projection.class)
public abstract class ProjectionMixin {

    @ModifyArg(method = "getMatrix", at = @At(value = "INVOKE", target = "Lorg/joml/Matrix4f;setPerspective(FFFFZ)Lorg/joml/Matrix4f;"), index = 1)
    private float ashy$aspect(float aspect) {
        return AspectRatio.aspect(aspect);
    }
}
