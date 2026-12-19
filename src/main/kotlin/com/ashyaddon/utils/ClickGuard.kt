package com.ashyaddon.utils

import com.ashyaddon.events.TickStartEvent
import com.ashyaddon.features.movement.MoveFixModule
import com.odtheking.odin.OdinMod.mc
import com.odtheking.odin.events.TickEvent
import com.odtheking.odin.events.core.on
import net.minecraft.client.KeyMapping
import net.minecraft.world.phys.EntityHitResult
import net.minecraft.world.phys.HitResult

/**
 * Holds clicks back a tick when the server doesn't have the slot or rotation they belong to yet: right after we
 * change the slot, while [SilentSwap] holds one, or as a server-side aim lets go. A held tap is pressed again next tick.
 */
object ClickGuard {
    private var swapped = false
    private var turnedBack = false
    private var attackOwed = false
    private var useOwed = false

    /** True while [useOn] is clicking. */
    var acting = false
        private set

    init {
        on<TickStartEvent> {
            val free = mc.player != null && mc.gui.screen() == null
            if (attackOwed && free) KeyMapping.click(mc.options.keyAttack.key)
            if (useOwed && free) KeyMapping.click(mc.options.keyUse.key)
            attackOwed = false
            useOwed = false
        }
        // after this tick's clicks and movement packet have gone out
        on<TickEvent.End> {
            swapped = false
            turnedBack = false
        }
    }

    fun slotChanged() {
        swapped = true
    }

    fun aimLetGo() {
        turnedBack = true
    }

    /** For the packet senders: nothing may go out in the tick the slot changed. */
    @JvmStatic
    fun blocksPackets() = swapped

    private fun holds() = !acting && (swapped || SilentSwap.isSilent || MoveFixModule.letGoForClick() || turnedBack)

    /** For macros that click along the camera: whether the server has that rotation and the held slot. */
    fun settled() = !holds() && !SilentAim.active

    @JvmStatic
    fun holdsAttack(): Boolean = holds().also { if (it) attackOwed = true }

    @JvmStatic
    fun holdsUse(): Boolean = holds().also { if (it) useOwed = true }

    // a held attack key carries on by itself next tick
    @JvmStatic
    fun holdsMining(): Boolean = swapped || SilentSwap.isSilent || turnedBack

    /** Right clicks [hit] through the game's own use path, so the item use, off hand and swing that go with it are sent too. */
    fun useOn(hit: HitResult): Boolean {
        val self = mc.player ?: return false
        if (swapped || self.isUsingItem || self.isHandsBusy || mc.gameMode?.isDestroying != false) return false
        val crosshair = mc.hitResult
        val crosshairEntity = mc.crosshairPickEntity
        mc.hitResult = hit
        mc.crosshairPickEntity = (hit as? EntityHitResult)?.entity
        acting = true
        try {
            mc.startUseItem()
        } finally {
            acting = false
            mc.hitResult = crosshair
            mc.crosshairPickEntity = crosshairEntity
        }
        return true
    }
}
