package com.ashyaddon.features.render

import com.ashyaddon.Categories
import com.odtheking.odin.OdinMod
import com.odtheking.odin.clickgui.settings.impl.BooleanSetting
import com.odtheking.odin.clickgui.settings.impl.NumberSetting
import com.odtheking.odin.events.GuiEvent
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Category
import com.odtheking.odin.features.Module
import com.odtheking.odin.utils.render.hollowFill
import com.odtheking.odin.utils.Color
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements
import net.minecraft.core.component.DataComponents
import net.minecraft.resources.Identifier
import net.minecraft.world.item.ItemStack

/** Ravengard marks rarity with the item's tooltip style. */
object ItemRarity : Module(
    name = "Item Rarity",
    category = Category.RENDER,
    description = "Colours each slot by its Ravengard rarity."
) {
    private val opacity by NumberSetting("Opacity", 75, 0..100, 5, desc = "How strong the colour on each slot is.", unit = "%")
    private val highlightCommon by BooleanSetting("Highlight Common", true, desc = "Also colours common items.")
    private val containers by BooleanSetting("Containers", true, desc = "Colours slots in chests and other menus.")
    private val hotbar by BooleanSetting("Hotbar", true, desc = "Colours your hotbar slots.")

    private const val COMMON = 0xB0B4BC

    fun rarityOf(stack: ItemStack): String? =
        if (stack.isEmpty) null else stack.get(DataComponents.TOOLTIP_STYLE)?.path?.lowercase()

    fun colourOf(rarity: String): Int = when (rarity) {
        "common" -> COMMON
        "uncommon" -> 0x30AC35
        "rare" -> 0x2E81E3
        "epic" -> 0xB44AE3
        "legendary" -> 0xFFB43C
        "mythic" -> 0xFF4AE0
        "divine" -> 0x4AE1E3
        else -> 0x9AA7B2
    }

    private fun colorFor(stack: ItemStack): Int? {
        val colour = colourOf(rarityOf(stack) ?: return null)
        return if (colour == COMMON && !highlightCommon) null else colour
    }

    init {
        on<GuiEvent.RenderSlot> {
            if (!containers || !slot.hasItem()) return@on
            val rgb = colorFor(slot.item) ?: return@on
            val alpha = (opacity / 100.0 * 255.0 * 0.5).toInt()
            if (alpha > 0) guiGraphics.fill(slot.x, slot.y, slot.x + 16, slot.y + 16, (alpha shl 24) or rgb)
        }

        HudElementRegistry.attachElementAfter(VanillaHudElements.HOTBAR, Identifier.fromNamespaceAndPath("ashyaddon", "item_rarity")) { graphics, _ ->
            val player = mc.player
            if (!enabled || !hotbar || player == null || mc.gui.hud.isHidden || mc.gui.screen() != null) return@attachElementAfter
            val alpha = (opacity / 100.0 * 255.0).toInt()
            if (alpha <= 0) return@attachElementAfter
            val left = graphics.guiWidth() / 2 - 91
            val top = graphics.guiHeight() - 22
            for (i in 0 until 9) {
                val rgb = colorFor(player.inventory.getItem(i)) ?: continue
                graphics.hollowFill(left + 1 + i * 20, top + 1, 20, 20, 1, Color((alpha shl 24) or rgb))
            }
        }
    }
}
