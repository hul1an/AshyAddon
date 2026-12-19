package com.ashyaddon.mixin;

import com.odtheking.odin.clickgui.settings.impl.ColorSetting;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = ColorSetting.class, remap = false)
public interface ColorSettingAccessor {

    @Accessor("allowAlpha")
    boolean ashy$allowAlpha();
}
