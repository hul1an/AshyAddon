package com.ashyaddon.mixin;

import com.ashyaddon.events.AshyEvents;
import com.ashyaddon.features.movement.Blink;
import com.ashyaddon.features.render.PlayerEsp;
import com.ashyaddon.utils.ClickGuard;
import com.ashyaddon.utils.blink.TickBlink;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Minecraft.class)
public abstract class MinecraftMixin {

    @Inject(method = "startAttack", at = @At("HEAD"), cancellable = true)
    private void ashy$holdAttack(CallbackInfoReturnable<Boolean> cir) {
        if (ClickGuard.holdsAttack()) cir.setReturnValue(false);
    }

    @Inject(method = "startUseItem", at = @At("HEAD"), cancellable = true)
    private void ashy$holdUse(CallbackInfo ci) {
        if (ClickGuard.holdsUse()) ci.cancel();
    }

    @Inject(method = "continueAttack", at = @At("HEAD"), cancellable = true)
    private void ashy$holdMining(boolean down, CallbackInfo ci) {
        if (down && ClickGuard.holdsMining()) ci.cancel();
    }

    @Inject(method = "handleKeybinds", at = @At("HEAD"))
    private void ashy$blinkKeys(CallbackInfo ci) {
        Blink.onKeybinds();
    }

    @Inject(method = "renderFrame", at = @At("HEAD"))
    private void ashy$frame(CallbackInfo ci) {
        TickBlink.onFrame();
        AshyEvents.frame();
    }

    @Inject(method = "shouldEntityAppearGlowing", at = @At("HEAD"), cancellable = true)
    private void ashy$espGlow(Entity entity, CallbackInfoReturnable<Boolean> cir) {
        if (PlayerEsp.glows(entity)) cir.setReturnValue(true);
    }
}
