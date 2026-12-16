package com.ashyaddon.utils

import com.odtheking.odin.OdinMod.mc
import net.minecraft.core.component.DataComponents

// Ravengard is Hypixel's PvP mode; its towns are safe zones where container macros stay off.
object Places {
    private val TOWN = arrayOf("ravenport", "raven's nest", "raven’s nest", "armorer", "blacksmith")

    fun inTown(): Boolean {
        val text = ScoreboardUtils.sidebarText().lowercase()
        return TOWN.any { it in text }
    }

    fun inRavengard(): Boolean {
        val player = mc.player ?: return false
        val inventory = player.inventory
        for (slot in 0 until inventory.containerSize) {
            val model = inventory.getItem(slot).get(DataComponents.ITEM_MODEL) ?: continue
            if (model.namespace == "hypixel_ravengard") return true
        }
        val text = ScoreboardUtils.sidebarText().lowercase()
        return "ravenport" in text || "raven's nest" in text || "raven’s nest" in text
    }
}
