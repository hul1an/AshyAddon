package com.ashyaddon.features.ravenguard

import com.ashyaddon.Categories
import com.ashyaddon.events.ContainerOverlayEvent
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Module
import com.odtheking.odin.utils.render.roundedRect
import com.odtheking.odin.utils.render.text
import com.odtheking.odin.utils.Color
import net.minecraft.core.component.DataComponents
import net.minecraft.world.item.ItemStack

object CrownValue : Module(
    name = "(A) Crown Value",
    category = Categories.RAVENGUARD,
    description = "What your inventory and the open chest or bag are worth in Ravengard crowns."
) {
    private const val CROWN = 0x1F451
    private val NUMBER = Regex("([0-9][0-9,]*)")

    /** The crown line with the emoji wins; a bare "Crowns" line is the fallback. */
    fun crownValue(stack: ItemStack): Int? {
        if (stack.isEmpty) return null
        val lore = stack.get(DataComponents.LORE) ?: return null
        var fallback: Int? = null
        for (line in lore.lines()) {
            val text = line.string
            val hasEmoji = text.codePoints().anyMatch { it == CROWN }
            if (!hasEmoji && "Crowns" !in text) continue
            val value = NUMBER.find(text)?.groupValues?.get(1)?.replace(",", "")?.toIntOrNull() ?: continue
            if (hasEmoji) return value
            if (fallback == null) fallback = value
        }
        return fallback
    }

    init {
        on<ContainerOverlayEvent> {
            val inventory = mc.player?.inventory ?: return@on
            var mine = 0L
            var chest = 0L
            for (slot in screen.menu.slots) {
                if (!slot.hasItem()) continue
                val value = crownValue(slot.item) ?: continue
                if (slot.container === inventory) mine += value.toLong() * slot.item.count else chest += value.toLong() * slot.item.count
            }
            val rows = listOfNotNull("Crown Value", "Inventory: $mine Crowns", if (chest > 0) "Chest: $chest Crowns" else null)
            val width = rows.maxOf { mc.font.width(it) } + 14
            graphics.roundedRect(5, 5, 5 + width, 5 + 14 + 13 * (rows.size - 1) + 9, 0xD0101012.toInt(), 4f)
            rows.forEachIndexed { i, row -> graphics.text(row, 12, 10 + 13 * i, if (i == 1) Color(0xFFE0E0E0.toInt()) else Color(0xFFC9A0FF.toInt())) }
        }
    }
}
