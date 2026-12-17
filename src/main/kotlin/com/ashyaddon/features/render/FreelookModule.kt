package com.ashyaddon.features.render

import com.ashyaddon.events.TickStartEvent
import com.ashyaddon.utils.Freelook
import com.mojang.blaze3d.platform.InputConstants
import com.odtheking.odin.clickgui.settings.impl.KeybindSetting
import com.odtheking.odin.clickgui.settings.impl.KeybindSetting.Companion.isDown
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Category
import com.odtheking.odin.features.Module

object FreelookModule : Module(
    name = "(A) Freelook",
    category = Category.RENDER,
    description = "Move the camera around the player while holding the chosen key."
) {
    private val lookKey by KeybindSetting("Key", InputConstants.getKey("key.keyboard.left.alt"), desc = "Held to look around without turning the way you are moving.")

    init {
        on<TickStartEvent> {
            val player = mc.player
            if (player != null && mc.gui.screen() == null && lookKey.isDown()) Freelook.start(player.yRot, player.xRot)
            else Freelook.stop()
        }
    }

    override fun onDisable() {
        Freelook.stop()
        super.onDisable()
    }
}
