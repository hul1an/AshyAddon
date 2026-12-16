package com.ashyaddon.mixin;

import com.ashyaddon.features.render.ChatInGui;
import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(KeyboardHandler.class)
public abstract class KeyboardHandlerMixin {

    @Inject(method = "keyPress", at = @At("HEAD"), cancellable = true)
    private void ashy$chatInGuiKey(long window, int action, KeyEvent event, CallbackInfo ci) {
        if (ChatInGui.keyPress(action, event)) ci.cancel();
    }

    @Inject(method = "charTyped", at = @At("HEAD"), cancellable = true)
    private void ashy$chatInGuiChar(long window, CharacterEvent event, CallbackInfo ci) {
        if (ChatInGui.charTyped(event)) ci.cancel();
    }
}
