package com.ashyaddon.mixin;

import com.ashyaddon.AshyAddon;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.odtheking.odin.clickgui.ui.Panel;
import com.odtheking.odin.features.Module;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;

@Mixin(value = Panel.class, remap = false)
public abstract class PanelMixin {

    // Odin sorts a panel by name width; Ashy variants go straight under the module they copy
    @ModifyExpressionValue(method = "Content", at = @At(value = "INVOKE", target = "Lkotlin/collections/CollectionsKt;sortedWith(Ljava/lang/Iterable;Ljava/util/Comparator;)Ljava/util/List;"))
    private List<Module> ashy$placeVariants(List<Module> sorted) {
        return AshyAddon.placeVariants(sorted);
    }
}
