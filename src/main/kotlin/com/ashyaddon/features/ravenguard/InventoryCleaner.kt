package com.ashyaddon.features.ravenguard

import com.ashyaddon.Categories
import com.ashyaddon.utils.HealItems
import com.ashyaddon.utils.InvActions
import com.ashyaddon.utils.Places
import com.odtheking.odin.clickgui.settings.impl.BooleanSetting
import com.odtheking.odin.clickgui.settings.impl.NumberSetting
import com.odtheking.odin.events.TickEvent
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Module
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.client.gui.screens.inventory.InventoryScreen
import net.minecraft.world.inventory.ContainerInput

object InventoryCleaner : Module(
    name = "(A) Inventory Cleaner",
    category = Categories.RAVENGUARD,
    description = "Drops Ravengard items worth less than a set number of crowns."
) {
    private val minValue by NumberSetting("Min Crowns", 5, 0..100, 1, desc = "Bins anything worth less than this.")
    private val delay by NumberSetting("Delay", 150, 60..600, 10, desc = "How long to wait between dropping one item and the next.", unit = "ms")
    private val keepHeals by BooleanSetting("Keep Heals", true, desc = "Never bins healing items, whatever they are worth.")

    private var lastContainerId = Int.MIN_VALUE

    init {
        on<TickEvent.End> {
            val player = mc.player ?: return@on
            val screen = mc.gui.screen() as? AbstractContainerScreen<*> ?: return@on
            val menu = screen.menu
            InvActions.onContainer(menu.containerId, screen.title.string)
            if (InvActions.isExcluded(menu.containerId) || (Places.inTown() && screen !is InventoryScreen)) return@on
            if (menu.containerId != lastContainerId) {
                lastContainerId = menu.containerId
                InvActions.mark(250, 220)
                return@on
            }
            if (!menu.carried.isEmpty || !InvActions.ready()) return@on
            val inventory = player.inventory
            for ((i, slot) in menu.slots.withIndex()) {
                if (slot.container !== inventory || !slot.hasItem()) continue
                if (keepHeals && HealItems.isHeal(slot.item)) continue
                val value = CrownValue.crownValue(slot.item) ?: continue
                if (value >= minValue) continue
                InvActions.click(menu.containerId, i, 1, ContainerInput.THROW)
                InvActions.mark(delay, 80)
                return@on
            }
        }
    }

    override fun onDisable() {
        super.onDisable()
        lastContainerId = Int.MIN_VALUE
    }
}
