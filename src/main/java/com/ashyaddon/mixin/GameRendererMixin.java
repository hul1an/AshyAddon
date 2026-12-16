package com.ashyaddon.mixin;

import com.ashyaddon.features.render.AspectRatio;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(GameRenderer.class)
public abstract class GameRendererMixin {

    @ModifyArg(method = "getProjectionMatrix", at = @At(value = "INVOKE", target = "Lorg/joml/Matrix4f;perspective"), index = 1)
    private float ashy$aspect(float aspect) {
        return AspectRatio.aspect(aspect);
    }
}
