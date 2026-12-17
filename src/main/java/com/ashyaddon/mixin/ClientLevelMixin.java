package com.ashyaddon.mixin;

import com.ashyaddon.features.render.QolVisuals;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientLevel.class)
public abstract class ClientLevelMixin {

    @Inject(method = "addDestroyBlockEffect", at = @At("HEAD"), cancellable = true)
    private void ashy$hideDestroyParticles(BlockPos pos, BlockState state, CallbackInfo ci) {
        if (QolVisuals.hidesBlockBreak()) ci.cancel();
    }

    @Inject(method = "addBreakingBlockEffects", at = @At("HEAD"), cancellable = true)
    private void ashy$hideBreakingParticles(BlockPos pos, Direction side, boolean firstHit, CallbackInfo ci) {
        if (QolVisuals.hidesBlockBreak()) ci.cancel();
    }
}
