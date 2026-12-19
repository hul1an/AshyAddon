package com.ashyaddon.features.slayer

import com.ashyaddon.utils.AbilityPress
import com.odtheking.odin.OdinMod.mc
import net.minecraft.client.player.LocalPlayer

/** Swaps to an item, right clicks it on the next tick and goes straight back. One item at a time. */
internal class ItemUse {
    private val press = AbilityPress()
    private var slot = -1
    private var back = -1
    private var clicked = false
    private var ticks = 0

    /** Also for the tick it goes back on, so nothing is hit on the same tick as a swap. */
    var busy = false
        private set

    fun start(self: LocalPlayer, to: Int, backTo: Int) {
        slot = to
        back = backTo
        clicked = false
        ticks = 0
        busy = true
        self.inventory.selectedSlot = to
        press.settle()
        press.click()
    }

    fun tick(self: LocalPlayer) {
        press.beginTick()
        if (slot < 0) {
            busy = false
            return
        }
        val inventory = self.inventory
        // someone else picked another slot, so leave it there
        if (inventory.selectedSlot != slot) slot = -1
        else if (clicked || mc.gui.screen() != null || ++ticks > GIVE_UP_TICKS) {
            inventory.selectedSlot = back
            slot = -1
        } else press.click()
    }

    /** True when this is the click going out. */
    fun sawPacket(packet: Any): Boolean {
        val before = press.landed
        press.sawPacket(packet)
        // another mod's swap can get in between, and then the click went to its item
        if (slot < 0 || clicked || press.landed == before || mc.player?.inventory?.selectedSlot != slot) return false
        clicked = true
        return true
    }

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
