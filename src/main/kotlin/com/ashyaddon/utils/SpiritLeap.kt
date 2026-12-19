package com.ashyaddon.utils

import kotlin.random.Random
import com.ashyaddon.events.TickStartEvent
import com.ashyaddon.events.WorldChangeEvent
import com.odtheking.odin.OdinMod.mc
import com.odtheking.odin.events.core.on
import com.odtheking.odin.utils.clickSlot
import com.odtheking.odin.utils.noControlCodes
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.world.InteractionHand
import net.minecraft.world.item.ItemStack

/** Uses a Spirit Leap from the hotbar without changing the held slot, then picks a player in its menu. */
object SpiritLeap {
    private const val MENU_WAIT_TICKS = 30
    private var pendingName: String? = null
    private var waited = 0
    private var clickAt = 0L

    init {
        on<TickStartEvent> {
            val name = pendingName ?: return@on
            if (++waited > MENU_WAIT_TICKS) return@on run { pendingName = null }
            val screen = mc.gui.screen() as? AbstractContainerScreen<*> ?: return@on
            if (screen.title.string !in setOf("Spirit Leap", "Teleport to Player")) return@on
            val slot = screen.menu.slots.subList(11, 16).firstOrNull { it.item.hoverName.string.noControlCodes.substringAfter(' ').equals(name, true) }
                ?: return@on
            val now = System.currentTimeMillis()
            if (clickAt == 0L) clickAt = now + Random.nextLong(100, 200)
            if (now < clickAt) return@on
            mc.player?.clickSlot(slot.index)
            pendingName = null
        }
        on<WorldChangeEvent> { pendingName = null }
    }

    fun busy() = pendingName != null

    fun isLeap(stack: ItemStack): Boolean {
        val name = stack.hoverName.string.noControlCodes
        return "Spirit Leap" in name || "Infinileap" in name
    }

    fun request(name: String): Boolean {
        val player = mc.player ?: return false
        if (busy() || mc.gui.screen() != null) return false
        val slot = (0..8).firstOrNull { isLeap(player.inventory.getItem(it)) } ?: return false.also { ashyMessage("No Spirit Leap on your hotbar.") }
        pendingName = name
        waited = 0
        clickAt = 0L
        SilentSwap.useSlot(slot, { mc.gameMode?.useItem(player, InteractionHand.MAIN_HAND) }, { pendingName = null })
        return true
    }
}
