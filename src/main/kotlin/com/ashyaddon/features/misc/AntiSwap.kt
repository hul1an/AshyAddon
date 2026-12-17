package com.ashyaddon.features.misc

import com.ashyaddon.Categories
import com.ashyaddon.events.TickStartEvent
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Module

object AntiSwap : Module(
    name = "(A) Anti Swap",
    category = Categories.MISC,
    description = "Stops your swap key moving items between your hands."
) {
    init {
        on<TickStartEvent> {
            if (mc.player == null) return@on
            while (mc.options.keySwapOffhand.consumeClick()) Unit
        }
    }
}
