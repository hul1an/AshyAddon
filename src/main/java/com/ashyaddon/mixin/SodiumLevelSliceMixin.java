package com.ashyaddon.mixin;

import com.ashyaddon.utils.SeeThroughBlocks;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

// Sodium builds chunks from its own copy of the world
@Pseudo
@Mixin(targets = "net.caffeinemc.mods.sodium.client.world.LevelSlice", remap = false)
public abstract class SodiumLevelSliceMixin {

    @Inject(method = "getBlockState(III)Lnet/minecraft/world/level/block/state/BlockState;", at = @At("HEAD"), cancellable = true)
    private void ashy$seeThrough(int x, int y, int z, CallbackInfoReturnable<BlockState> cir) {
        if (SeeThroughBlocks.hides(x, y, z)) cir.setReturnValue(Blocks.AIR.defaultBlockState());
    }
}
