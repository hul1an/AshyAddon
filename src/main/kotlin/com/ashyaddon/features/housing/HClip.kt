package com.ashyaddon.features.housing

import com.ashyaddon.utils.HypixelGame
import com.ashyaddon.Categories
import com.ashyaddon.events.TickStartEvent
import com.ashyaddon.utils.Clip
import com.odtheking.odin.clickgui.settings.impl.NumberSetting
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Module

/** Fires once and switches itself off; bind it to a key. */
object HClip : Module(
    name = "(A) HClip",
    category = Categories.HOUSING,
    description = "Teleport forwards through walls. Only runs in Housing."
) {
    private val distance by NumberSetting("Distance", 3.0, -64.0..64.0, 0.5, desc = "How far to move the way you're facing. Negative moves you backwards.", unit = "b")

    init {
        on<TickStartEvent> {
            if (HypixelGame.inHousing()) Clip.horizontal(distance) else Clip.notInHousing()
            toggle()
        }
    }
}
