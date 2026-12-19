package com.ashyaddon.features.ravenguard

import com.ashyaddon.utils.Hotbar
import com.ashyaddon.Categories
import com.ashyaddon.events.TickStartEvent
import com.ashyaddon.utils.HealItems
import com.ashyaddon.utils.KeyState
import com.ashyaddon.utils.ScoreboardUtils
import com.odtheking.odin.clickgui.settings.impl.BooleanSetting
import com.odtheking.odin.clickgui.settings.impl.NumberSetting
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Module
import net.minecraft.core.component.DataComponents
import net.minecraft.world.InteractionHand
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.item.ItemStack

/** Ravengard heals: swaps to the first hotbar item whose lore mentions healing and uses it. */
object AutoBandage : Module(
    name = "(A) Auto Bandage",
    category = Categories.RAVENGUARD,
    description = "Heals you when you get low."
) {
    private val health by NumberSetting("Health", 90, 1..200, 1, desc = "Heals when your health drops to this or below, read off the SkyBlock health bar.")
    private val delay by NumberSetting("Delay", 1200, 300..5000, 50, desc = "The shortest gap between two heals, so one heal doesn't cut off the last.", unit = "ms")
    private val swapBack by BooleanSetting("Swap Back", false, desc = "Puts the item you were holding back in your hand once the heal is done.")

    private val OVER_SECONDS = Regex("over\\s+(\\d+(?:\\.\\d+)?)\\s+second")
    // give the slot change a moment to reach the server before using
    private const val SWAP_SETTLE_MS = 120L

    private var nextAllowed = 0L
    private var swappedAt = 0L
    private var returnSlot = -1
    private var lastHealth = -1
    private var holdingUse = false

    init {
        on<TickStartEvent> {
            val player = mc.player
            val gameMode = mc.gameMode
            val bar = ScoreboardUtils.health()
            if (player == null || gameMode == null || mc.connection == null || mc.gui.screen() != null || bar == null || bar[0] <= 0) {
                releaseUse()
                lastHealth = -1
                return@on
            }
            val inventory = player.inventory
            val now = System.currentTimeMillis()
            val current = bar[0]
            val low = current <= health
            val rising = lastHealth >= 0 && current > lastHealth
            lastHealth = current
            when {
                !low -> if (holdingUse) releaseUse() else restoreSlot(inventory)
                rising && !player.isUsingItem -> releaseUse()
                now < nextAllowed -> releaseUse()
                else -> {
                    val slot = findHeal(inventory)
                    if (slot < 0) {
                        releaseUse()
                        restoreSlot(inventory)
                    } else if (inventory.selectedSlot != slot) {
                        if (swapBack && returnSlot < 0) returnSlot = inventory.selectedSlot
                        releaseUse()
                        Hotbar.select(slot)
                        swappedAt = now
                    } else if (now - swappedAt >= SWAP_SETTLE_MS) {
                        if (!player.isUsingItem) gameMode.useItem(player, InteractionHand.MAIN_HAND)
                        if (player.isUsingItem) {
                            mc.options.keyUse.isDown = true
                            holdingUse = true
                        } else {
                            nextAllowed = now + maxOf(delay.toLong(), channelMs(inventory.getItem(slot)) + 400L)
                        }
                    }
                }
            }
        }
    }

    private fun channelMs(stack: ItemStack): Long {
        val lore = stack.get(DataComponents.LORE) ?: return 0L
        for (line in lore.lines()) {
            val match = OVER_SECONDS.find(line.string.lowercase()) ?: continue
            return ((match.groupValues[1].toDoubleOrNull() ?: return 0L) * 1000.0).toLong()
        }
        return 0L
    }

    private fun restoreSlot(inventory: Inventory) {
        if (returnSlot < 0) return
        if (swapBack && returnSlot < 9 && inventory.selectedSlot != returnSlot) Hotbar.select(returnSlot)
        returnSlot = -1
    }

    private fun releaseUse() {
        if (!holdingUse) return
        holdingUse = false
        KeyState.restore(mc, mc.options.keyUse, false)
    }

    private fun findHeal(inventory: Inventory): Int = (0..8).firstOrNull { HealItems.isHeal(inventory.getItem(it)) } ?: -1

    override fun onDisable() {
        super.onDisable()
        releaseUse()
        returnSlot = -1
    }
}
