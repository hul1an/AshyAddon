package com.ashyaddon.features.misc

import com.ashyaddon.utils.Hotbar
import com.ashyaddon.Categories
import com.ashyaddon.events.TickStartEvent
import com.ashyaddon.utils.ScoreboardUtils
import com.ashyaddon.utils.SilentSwap
import com.odtheking.odin.clickgui.settings.impl.BooleanSetting
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Module
import com.odtheking.odin.utils.skyblock.LocationUtils
import net.minecraft.client.player.LocalPlayer
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.enchantment.Enchantments
import net.minecraft.world.level.block.AbstractChestBlock
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.HitResult

object AutoTool : Module(
    name = "(A) Auto Tool",
    category = Categories.MISC,
    description = "Switches to the best tool for the block you're mining."
) {
    private val sneakOnly by BooleanSetting("Sneak Only", false, desc = "Only picks a tool when you start mining while crouching.")

    private var originalSlot = -1
    private var switchedTo = -1

    init {
        on<TickStartEvent> {
            val self = mc.player
            if (self == null || mc.level == null) return@on forget()
            val inventory = self.inventory
            if (switchedTo >= 0 && inventory.selectedSlot != switchedTo) forget()
            val state = mining(self) ?: return@on switchBack(self)
            if (switchedTo < 0 && sneakOnly && !mc.options.keyShift.isDown) return@on
            val best = bestSlot(inventory, state)
            if (best == inventory.selectedSlot) return@on
            if (originalSlot < 0) originalSlot = inventory.selectedSlot
            Hotbar.select(best)
            switchedTo = best
        }
    }

    private fun mining(self: LocalPlayer): BlockState? {
        val level = mc.level ?: return null
        if (mc.gui.screen() != null || mc.gameMode == null || !mc.options.keyAttack.isDown || self.isSpectator || self.abilities.instabuild ||
            self.isUsingItem || SilentSwap.isSilent || LocationUtils.isInSkyblock) return null
        val hit = mc.hitResult as? BlockHitResult ?: return null
        if (hit.type != HitResult.Type.BLOCK) return null
        val state = level.getBlockState(hit.blockPos)
        if (state.isAir || state.getDestroySpeed(level, hit.blockPos) < 0f) return null
        // Bed Wars team chests can't be broken
        if (state.block is AbstractChestBlock<*> && "bed wars" in ScoreboardUtils.title()) return null
        return state
    }

    /** Keeps the held slot unless another is strictly better. */
    private fun bestSlot(inventory: Inventory, state: BlockState): Int {
        var best = inventory.selectedSlot
        var bestScore = score(inventory.getItem(best), state)
        for (slot in 0 until Inventory.getSelectionSize()) {
            val score = score(inventory.getItem(slot), state)
            if (score > bestScore) {
                best = slot
                bestScore = score
            }
        }
        return best
    }

    private fun score(stack: ItemStack, state: BlockState): Float {
        var speed = stack.getDestroySpeed(state)
        if (speed > 1f) {
            val efficiency = stack.enchantments.entrySet().firstOrNull { it.key.`is`(Enchantments.EFFICIENCY) }?.intValue ?: 0
            if (efficiency > 0) speed += efficiency * efficiency + 1
        }
        val harvests = !state.requiresCorrectToolForDrops() || stack.isCorrectToolForDrops(state)
        return speed / if (harvests) 30f else 100f
    }

    private fun switchBack(self: LocalPlayer) {
        if (originalSlot >= 0 && self.inventory.selectedSlot == switchedTo) Hotbar.select(originalSlot)
        forget()
    }

    private fun forget() {
        originalSlot = -1
        switchedTo = -1
    }

    override fun onDisable() {
        super.onDisable()
        mc.player?.let { switchBack(it) }
    }
}
