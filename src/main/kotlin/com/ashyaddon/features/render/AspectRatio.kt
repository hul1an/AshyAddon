package com.ashyaddon.features.render

import com.odtheking.odin.clickgui.settings.impl.NumberSetting
import com.odtheking.odin.features.Category
import com.odtheking.odin.features.Module

object AspectRatio : Module(
    name = "(A) Aspect Ratio",
    category = Category.RENDER,
    description = "Stretches the game to another aspect ratio."
) {
    private val ratio by NumberSetting("Ratio", 1.78, 0.5..5.0, 0.01, desc = "The shape of the picture. 1.78 is 16:9, 1.33 is 4:3.")

    @JvmStatic
    fun aspect(windowAspect: Float): Float = if (enabled) ratio.toFloat() else windowAspect
}
