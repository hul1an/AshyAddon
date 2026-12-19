package com.ashyaddon.features.slayer

import com.ashyaddon.utils.AbilityPress
import com.odtheking.odin.OdinMod.mc
import net.minecraft.client.player.LocalPlayer

/** Swaps to an item, right clicks it on the next tick and goes straight back. One item at a time. */
internal class ItemUse {
    private val press = AbilityPress()
    private var slot = -1
    private var back = -1
    private var before = 0
    private var ticks = 0

    /** Also for the tick it goes back on, so nothing is hit on the same tick as a swap. */
    var busy = false
        private set

    fun start(self: LocalPlayer, to: Int, backTo: Int) {
        slot = to
        back = backTo
        before = press.landed
        ticks = 0
        busy = true
        self.inventory.selectedSlot = to
        press.settle()
        press.click()
    }

    /** True on the tick after the click went out. */
    fun tick(self: LocalPlayer): Boolean {
        press.beginTick()
        if (slot < 0) {
            busy = false
            return false
        }
        val used = press.landed > before
        val inventory = self.inventory
        // someone else picked another slot, so leave it there
        if (inventory.selectedSlot != slot) slot = -1
        else if (used || mc.gui.screen() != null || ++ticks > GIVE_UP_TICKS) {
            inventory.selectedSlot = back
            slot = -1
        } else press.click()
        return used
    }

    fun sawPacket(packet: Any) = press.sawPacket(packet)

    fun cancel() {
        press.beginTick()
        if (slot >= 0) mc.player?.inventory?.let { if (it.selectedSlot == slot) it.selectedSlot = back }
        slot = -1
        busy = false
    }

    private companion object {
        const val GIVE_UP_TICKS = 12
    }
}
