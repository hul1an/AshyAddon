package com.ashyaddon.mixin;

import com.ashyaddon.utils.TextSwap;
import net.minecraft.client.gui.Font;
import net.minecraft.util.FormattedCharSequence;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

// Privacy's name and scoreboard swaps, applied to every piece of text drawn and to its measured width
@Mixin(Font.class)
public abstract class FontMixin {

    @ModifyVariable(method = "prepareText(Ljava/lang/String;FFIZI)Lnet/minecraft/client/gui/Font$PreparedText;", at = @At("HEAD"), argsOnly = true)
    private String ashy$swapString(String text) {
        return TextSwap.swap(text);
    }

    @ModifyVariable(method = "prepareText(Lnet/minecraft/util/FormattedCharSequence;FFIZZI)Lnet/minecraft/client/gui/Font$PreparedText;", at = @At("HEAD"), argsOnly = true)
    private FormattedCharSequence ashy$swapSequence(FormattedCharSequence text) {
        return TextSwap.swap(text);
    }

    @ModifyVariable(method = "width(Ljava/lang/String;)I", at = @At("HEAD"), argsOnly = true)
    private String ashy$swapStringWidth(String text) {
        return TextSwap.swap(text);
    }

    @ModifyVariable(method = "width(Lnet/minecraft/util/FormattedCharSequence;)I", at = @At("HEAD"), argsOnly = true)
    private FormattedCharSequence ashy$swapSequenceWidth(FormattedCharSequence text) {
        return TextSwap.swap(text);
    }
}
