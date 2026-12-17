package com.ashyaddon.features.ravenguard

import com.ashyaddon.Categories
import com.ashyaddon.utils.HealItems
import com.ashyaddon.utils.InvActions
import com.ashyaddon.utils.Places
import com.odtheking.odin.clickgui.settings.impl.NumberSetting
import com.odtheking.odin.events.TickEvent
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Module
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.world.Container
import net.minecraft.world.inventory.AbstractContainerMenu
import net.minecraft.world.inventory.ContainerInput

/** Works while any inventory screen is open; it swaps heals into place one at a time. */
object HealSlots : Module(
    name = "(A) Heal Slots",
    category = Categories.RAVENGUARD,
    description = "Pins your Ravengard heals to the same hotbar slots."
) {
    private val firstSlot by NumberSetting("First Hotbar Slot", 7, 1..9, 1, desc = "The first hotbar slot heals are pinned to.")
    private val count by NumberSetting("Heal Slots", 3, 1..4, 1, desc = "How many slots from there are kept for heals.")
    private val delay by NumberSetting("Delay", 200, 80..800, 10, desc = "How long to wait between moving one item and the next.", unit = "ms")

    init {
        on<TickEvent.End> {
            val player = mc.player ?: return@on
            val screen = mc.gui.screen() as? AbstractContainerScreen<*> ?: return@on
            if (Places.inTown()) return@on
            val menu = screen.menu
            if (!menu.carried.isEmpty || !InvActions.ready()) return@on
            val inventory = player.inventory
            val first = firstSlot - 1
            for (destination in first until minOf(first + count, 9)) {
                if (HealItems.isHeal(inventory.getItem(destination))) continue
                val source = (0 until 36).firstOrNull { (it < first || it >= first + count) && HealItems.isHeal(inventory.getItem(it)) } ?: return@on
                val index = menuSlotIndex(menu, inventory, source) ?: return@on
                InvActions.click(menu.containerId, index, destination, ContainerInput.SWAP)
                InvActions.mark(delay, 80)
                return@on
            }
        }
    }

    private fun menuSlotIndex(menu: AbstractContainerMenu, inventory: Container, containerSlot: Int): Int? =
        menu.slots.firstOrNull { it.container === inventory && it.containerSlot == containerSlot }?.index
}
