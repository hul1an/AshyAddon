package com.ashyaddon.mixin;

import com.ashyaddon.features.misc.SpeedMine;
import com.ashyaddon.utils.ClickGuard;
import com.ashyaddon.utils.SilentAim;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.world.InteractionResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(MultiPlayerGameMode.class)
public abstract class MultiPlayerGameModeMixin {

    @Inject(method = {"useItem", "useItemOn", "interact"}, at = @At("HEAD"), cancellable = true)
    private void ashy$holdUse(CallbackInfoReturnable<InteractionResult> cir) {
        if (ClickGuard.blocksPackets()) cir.setReturnValue(InteractionResult.FAIL);
    }

    @Inject(method = "attack", at = @At("HEAD"), cancellable = true)
    private void ashy$holdAttack(CallbackInfo ci) {
        if (ClickGuard.blocksPackets()) ci.cancel();
    }

    @Inject(method = {"startDestroyBlock", "continueDestroyBlock"}, at = @At("HEAD"), cancellable = true)
    private void ashy$holdMining(CallbackInfoReturnable<Boolean> cir) {
        if (ClickGuard.blocksPackets()) cir.setReturnValue(false);
    }

    // the use packet carries its own rotation, which has to agree with the one we send
    @ModifyExpressionValue(method = "lambda$useItem$0", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/player/Player;getYRot()F"))
    private float ashy$useYaw(float yaw) {
        return SilentAim.useYaw(yaw);
    }

    @ModifyExpressionValue(method = "lambda$useItem$0", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/player/Player;getXRot()F"))
    private float ashy$usePitch(float pitch) {
        return SilentAim.usePitch(pitch);
    }

    @ModifyExpressionValue(method = "continueDestroyBlock", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/state/BlockState;getDestroyProgress(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;)F"))
    private float ashy$speedMine(float perTick) {
        return SpeedMine.scale(perTick);
    }

    @ModifyExpressionValue(method = "continueDestroyBlock", at = @At(value = "CONSTANT", args = "intValue=5"))
    private int ashy$rebreak(int vanilla) {
        return SpeedMine.rebreakDelay(vanilla);
    }
}
