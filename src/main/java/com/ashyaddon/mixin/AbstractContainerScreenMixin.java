package com.ashyaddon.mixin;

import com.ashyaddon.events.AshyEvents;
import com.ashyaddon.features.macros.SlotLock;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AbstractContainerScreen.class)
public abstract class AbstractContainerScreenMixin {

    @Inject(method = "extractRenderState", at = @At("TAIL"))
    private void ashy$overlay(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick, CallbackInfo ci) {
        AshyEvents.containerOverlay((AbstractContainerScreen<?>) (Object) this, graphics);
    }

    @Inject(method = "slotClicked(Lnet/minecraft/world/inventory/Slot;IILnet/minecraft/world/inventory/ContainerInput;)V", at = @At("HEAD"), cancellable = true)
    private void ashy$slotLock(Slot slot, int slotId, int button, ContainerInput input, CallbackInfo ci) {
        if (SlotLock.onSlotClick((AbstractContainerScreen<?>) (Object) this, slot, button, input)) ci.cancel();
    }
}
