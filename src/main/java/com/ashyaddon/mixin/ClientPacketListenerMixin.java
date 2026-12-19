package com.ashyaddon.mixin;

import com.ashyaddon.utils.blink.TickBlink;
import kotlin.Unit;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

// Each handler is entered twice, on the network thread first; only the second one applies anything.
@Mixin(ClientPacketListener.class)
public abstract class ClientPacketListenerMixin {

    private static boolean ashy$applying() {
        return Minecraft.getInstance().isSameThread();
    }

    private ClientPacketListener ashy$self() {
        return (ClientPacketListener) (Object) this;
    }

    @Inject(method = "handleBlockUpdate", at = @At("HEAD"), cancellable = true)
    private void ashy$block(ClientboundBlockUpdatePacket packet, CallbackInfo ci) {
        if (ashy$applying() && TickBlink.holdBlock(packet, () -> ashy$self().handleBlockUpdate(packet))) ci.cancel();
    }

    @Inject(method = "handleChunkBlocksUpdate", at = @At("HEAD"), cancellable = true)
    private void ashy$blocks(ClientboundSectionBlocksUpdatePacket packet, CallbackInfo ci) {
        if (ashy$applying() && TickBlink.holdBlocks(packet, () -> ashy$self().handleChunkBlocksUpdate(packet))) ci.cancel();
    }

    @Inject(method = "handleSetEntityData", at = @At("HEAD"), cancellable = true)
    private void ashy$data(ClientboundSetEntityDataPacket packet, CallbackInfo ci) {
        if (ashy$applying() && TickBlink.holdOwnData(packet, part -> {
            ashy$self().handleSetEntityData(part);
            return Unit.INSTANCE;
        })) ci.cancel();
    }

    @Inject(method = "handleUpdateAttributes", at = @At("HEAD"), cancellable = true)
    private void ashy$attributes(ClientboundUpdateAttributesPacket packet, CallbackInfo ci) {
        if (ashy$applying() && TickBlink.holdAttributes(packet, () -> ashy$self().handleUpdateAttributes(packet))) ci.cancel();
    }

    @Inject(method = "handleUpdateMobEffect", at = @At("HEAD"), cancellable = true)
    private void ashy$effect(ClientboundUpdateMobEffectPacket packet, CallbackInfo ci) {
        if (ashy$applying() && TickBlink.holdEffect(packet, () -> ashy$self().handleUpdateMobEffect(packet))) ci.cancel();
    }

    @Inject(method = "handleRemoveMobEffect", at = @At("HEAD"), cancellable = true)
    private void ashy$effectGone(ClientboundRemoveMobEffectPacket packet, CallbackInfo ci) {
        if (ashy$applying() && TickBlink.holdEffect(packet, () -> ashy$self().handleRemoveMobEffect(packet))) ci.cancel();
    }

    @Inject(method = "handlePlayerAbilities", at = @At("HEAD"), cancellable = true)
    private void ashy$abilities(ClientboundPlayerAbilitiesPacket packet, CallbackInfo ci) {
        if (ashy$applying() && TickBlink.holdAbilities(() -> ashy$self().handlePlayerAbilities(packet))) ci.cancel();
    }

    @Inject(method = "handleSetEntityMotion", at = @At("HEAD"))
    private void ashy$hit(ClientboundSetEntityMotionPacket packet, CallbackInfo ci) {
        Minecraft minecraft = Minecraft.getInstance();
        if (ashy$applying() && minecraft.player != null && packet.id() == minecraft.player.getId()) TickBlink.beforeKnockback();
    }

    @Inject(method = "handleExplosion", at = @At("HEAD"))
    private void ashy$blast(ClientboundExplodePacket packet, CallbackInfo ci) {
        if (ashy$applying() && packet.playerKnockback().isPresent()) TickBlink.beforeKnockback();
    }
}
