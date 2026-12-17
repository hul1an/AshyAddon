package com.ashyaddon.features.macros

import com.ashyaddon.Categories
import com.ashyaddon.events.TickStartEvent
import com.ashyaddon.utils.InvActions
import com.odtheking.odin.clickgui.settings.impl.NumberSetting
import com.odtheking.odin.events.SetSlotEvent
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Module
import net.minecraft.world.inventory.AbstractContainerMenu
import net.minecraft.world.inventory.ChestMenu
import net.minecraft.world.inventory.ContainerInput
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import java.util.BitSet

/** Clicks each quartz note once as it reaches the bottom row; a slot is armed again when its note leaves. */
object AutoHarp : Module(
    name = "(A) Auto Harp",
    category = Categories.MACROS,
    description = "Automatically completes Melody's songs."
) {
    private val clickDelay by NumberSetting("Click Delay", 50, 50..300, 1, desc = "Minimum time between harp note clicks.", unit = "ms")

    private val alreadyClicked = BitSet()
    private var lastContainerId = Int.MIN_VALUE
    private var lastClickAtMs = 0L

    init {
        on<TickStartEvent> {
            val menu = harpMenu() ?: return@on reset()
            for (slot in 0 until harpAreaSize(menu)) noteChanged(menu, slot, menu.getSlot(slot).item)
        }

        on<SetSlotEvent> {
            val harp = harpMenu() ?: return@on
            if (harp === menu) noteChanged(harp, slotIndex, itemStack)
        }
    }

    private fun harpMenu(): ChestMenu? {
        val player = mc.player ?: return null
        val screen = mc.gui.screen() ?: return null
        if (mc.gameMode == null || !screen.title.string.startsWith("Harp - ")) return null
        val menu = player.containerMenu as? ChestMenu ?: return null
        if (menu.containerId != lastContainerId) {
            alreadyClicked.clear()
            lastContainerId = menu.containerId
        }
        return menu
    }

    private fun noteChanged(menu: AbstractContainerMenu, slot: Int, stack: ItemStack) {
        if (slot !in 0 until harpAreaSize(menu)) return
        if (stack.isEmpty || stack.item != Items.QUARTZ_BLOCK) return alreadyClicked.clear(slot)
        if (alreadyClicked.get(slot)) return
        val now = System.currentTimeMillis()
        if (now - lastClickAtMs < clickDelay) return
        InvActions.click(menu.containerId, slot, 0, ContainerInput.PICKUP)
        alreadyClicked.set(slot)
        lastClickAtMs = now
    }

    private fun harpAreaSize(menu: AbstractContainerMenu) = maxOf(0, menu.slots.size - 36)

    private fun reset() {
        alreadyClicked.clear()
        lastContainerId = Int.MIN_VALUE
        lastClickAtMs = 0L
    }

    override fun onEnable() {
        super.onEnable()
        reset()
    }
}
