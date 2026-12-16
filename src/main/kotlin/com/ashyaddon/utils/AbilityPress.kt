package com.ashyaddon.utils

import com.mojang.blaze3d.platform.InputConstants
import com.odtheking.odin.OdinMod.mc
import net.minecraft.client.KeyMapping
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket
import net.minecraft.network.protocol.game.ServerboundUseItemPacket

/**
 * Presses use for an item ability like a player would: arms first, waits for the right-click delay,
 * holds the key for one tick (or taps it), and counts presses Hypixel would fire an ability on.
 */
class AbilityPress(private val readyAt: Int = 0, private val taps: Boolean = false) {
    private var pressed = false
    private var holdSince = -1L
    var tick = 0L
        private set
    private var pressedOnTick = Long.MIN_VALUE
    var presses = 0
        private set
    var landed = 0
        private set
    private var waitingSince = Long.MIN_VALUE

    fun beginTick() {
        tick++
        release()
    }

    /** True on the tick the key goes down. Needs a tick of arming first. */
    fun click(): Boolean {
        if (!holding()) {
            holdSince = tick
            return false
        }
        if (tick <= holdSince || mc.options.keyUse.isDown) return false
        val player = mc.player
        val ready = if (taps) player == null || !player.isUsingItem else mc.rightClickDelay <= readyAt && (player == null || !player.isUsingItem)
        if (!ready) {
            if (waitingSince == Long.MIN_VALUE) waitingSince = tick
            if (tick - waitingSince > WAIT_TICKS) {
                waitingSince = Long.MIN_VALUE
                settle()
            } else holdSince = tick - 1
            return false
        }
        waitingSince = Long.MIN_VALUE
        if (taps) KeyMapping.click(InputConstants.getKey(mc.options.keyUse.saveString())) else mc.options.keyUse.isDown = true
        pressed = true
        pressedOnTick = tick
        presses++
        holdSince = tick
        return true
    }

    fun pressing() = pressed

    fun holding() = holdSince >= 0 && tick - holdSince <= HOLD_TICKS

    fun settle() {
        holdSince = -1
    }

    /** A right click at air or a block is what fires an ability; one at a mob does not. */
    fun sawPacket(packet: Any) {
        if (tick == pressedOnTick && (packet is ServerboundUseItemPacket || packet is ServerboundUseItemOnPacket)) landed++
    }

    fun reset() {
        release()
        holdSince = -1
        tick = 0
        pressedOnTick = Long.MIN_VALUE
        waitingSince = Long.MIN_VALUE
    }

    private fun release() {
        if (!pressed) return
        pressed = false
        if (!taps) mc.options.keyUse.isDown = false
    }

    private companion object {
        const val HOLD_TICKS = 4L
        const val WAIT_TICKS = 20L
    }
}
