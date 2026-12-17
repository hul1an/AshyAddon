package com.ashyaddon.features.macros

import com.ashyaddon.Categories
import com.ashyaddon.events.TickStartEvent
import com.ashyaddon.utils.InvActions
import com.odtheking.odin.clickgui.settings.impl.NumberSetting
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Module
import com.odtheking.odin.utils.noControlCodes
import net.minecraft.core.component.DataComponents
import net.minecraft.world.inventory.ContainerInput
import net.minecraft.world.item.ItemStack

object AutoJacobus : Module(
    name = "(A) Auto Jacobus",
    category = Categories.MACROS,
    description = "Buys and confirms the next Accessory Bag upgrade when Jacobus's menu opens."
) {
    private val delay by NumberSetting("Delay", 150, 50..1000, 50, desc = "How long to wait before each click once its button shows up.", unit = "ms")

    private enum class Step { UPGRADE, CONFIRM, DONE }

    private var step = Step.UPGRADE
    private var seenAtMs = 0L
    private var seenInMenu = Int.MIN_VALUE

    init {
        on<TickStartEvent> {
            val self = mc.player ?: return@on
            if (mc.gui.screen() == null) return@on advance(Step.UPGRADE)
            val menu = self.containerMenu
            if (step == Step.DONE || menu === self.inventoryMenu) return@on
            if (menu.containerId != seenInMenu) {
                seenInMenu = menu.containerId
                seenAtMs = 0L
            }
            for (slot in menu.slots) {
                if (slot.container === self.inventory || slot.item.isEmpty) continue
                val match = if (step == Step.UPGRADE) matches(slot.item, "accessory bag upgrades", "click to upgrade") else matches(slot.item, "confirm", "click to confirm")
                if (!match) continue
                val now = System.currentTimeMillis()
                if (seenAtMs == 0L) seenAtMs = now
                if (now - seenAtMs < delay) return@on
                InvActions.click(menu.containerId, slot.index, 0, ContainerInput.PICKUP)
                advance(if (step == Step.UPGRADE) Step.CONFIRM else Step.DONE)
                return@on
            }
        }
    }

    private fun matches(stack: ItemStack, wantedName: String, mark: String): Boolean {
        if (stack.hoverName.string.noControlCodes.trim().lowercase() != wantedName) return false
        return stack.get(DataComponents.LORE)?.lines()?.any { mark in it.string.noControlCodes.lowercase() } == true
    }

    private fun advance(next: Step) {
        step = next
        seenAtMs = 0L
    }

    override fun onEnable() {
        super.onEnable()
        advance(Step.UPGRADE)
    }
}
