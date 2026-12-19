package com.ashyaddon.features.misc

import com.ashyaddon.Categories
import com.ashyaddon.events.TickStartEvent
import com.odtheking.odin.clickgui.settings.impl.BooleanSetting
import com.odtheking.odin.clickgui.settings.impl.NumberSetting
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Module
import net.minecraft.world.InteractionHand
import net.minecraft.world.item.BlockItem

object FastPlace : Module(
    name = "(A) Fast Place",
    category = Categories.MISC,
    description = "Hold right click and blocks go down as fast as you set, not five a second."
) {
    private val delay by NumberSetting("Delay", 2, 1..4, 1, desc = "How long to wait between blocks while you hold right click. The game itself waits 4 ticks; 1 puts one down every tick.", unit = " ticks")
    private val blocksOnly by BooleanSetting("Blocks Only", true, desc = "Only speeds up placing blocks. Turn it off and anything you hold right click on goes at the same rate.")

    // vanilla right click cooldown
    private const val VANILLA_DELAY = 4

    init {
        // runs before the tick counts the cooldown down, so judge it as it will be after
        on<TickStartEvent> {
            val countdown = mc.rightClickDelay - 1
            if (countdown <= 0 || delay >= VANILLA_DELAY || VANILLA_DELAY - countdown < delay) return@on
            if (blocksOnly && InteractionHand.entries.none { mc.player?.getItemInHand(it)?.item is BlockItem }) return@on
            mc.rightClickDelay = 0
        }
    }
}
