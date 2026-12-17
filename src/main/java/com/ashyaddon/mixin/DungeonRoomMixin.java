package com.ashyaddon.mixin;

import com.ashyaddon.features.variants.AshyDungeonMap;
import com.odtheking.odin.features.impl.dungeon.map.tile.DungeonRoom;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = DungeonRoom.class, remap = false)
public abstract class DungeonRoomMixin {

    @Inject(method = "isViewable", at = @At("HEAD"), cancellable = true)
    private void ashy$reveal(CallbackInfoReturnable<Boolean> cir) {
        if (AshyDungeonMap.reveals((DungeonRoom) (Object) this)) cir.setReturnValue(true);
    }

    @Inject(method = "getMapSeen", at = @At("HEAD"), cancellable = true)
    private void ashy$colour(CallbackInfoReturnable<Boolean> cir) {
        if (AshyDungeonMap.coloursRoom((DungeonRoom) (Object) this)) cir.setReturnValue(true);
    }

    @Inject(method = "getShouldShowName", at = @At("HEAD"), cancellable = true)
    private void ashy$name(CallbackInfoReturnable<Boolean> cir) {
        if (AshyDungeonMap.namesRoom((DungeonRoom) (Object) this)) cir.setReturnValue(true);
    }
}
