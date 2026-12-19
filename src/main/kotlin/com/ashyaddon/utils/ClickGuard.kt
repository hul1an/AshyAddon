package com.ashyaddon.utils

import com.ashyaddon.events.TickStartEvent
import com.odtheking.odin.OdinMod.mc
import com.odtheking.odin.events.core.on
import net.minecraft.client.KeyMapping
import net.minecraft.world.phys.HitResult

/** Holds your clicks while [SilentSwap] has the slot, so they don't go out with its item, then presses them again. */
object ClickGuard {
    private var attackOwed = false
    private var useOwed = false
    private var acting = false

    init {
        on<TickStartEvent> {
            if (SilentSwap.isSilent) return@on
            val free = mc.player != null && mc.gui.screen() == null
            if (attackOwed && free) KeyMapping.click(mc.options.keyAttack.key)
            if (useOwed && free) KeyMapping.click(mc.options.keyUse.key)
            attackOwed = false
            useOwed = false
        }
    }

    @JvmStatic
    fun holdsAttack(): Boolean = SilentSwap.isSilent.also { if (it) attackOwed = true }

    @JvmStatic
    fun holdsUse(): Boolean = (SilentSwap.isSilent && !acting).also { if (it) useOwed = true }

    // a held attack key carries on by itself afterwards
    @JvmStatic
    fun holdsMining(): Boolean = SilentSwap.isSilent

    /** Right clicks [hit] through the game's own use path, with the rotation the server is being sent. */
    fun useOn(hit: HitResult): Boolean {
        val self = mc.player ?: return false
        if (self.isUsingItem || self.isHandsBusy || mc.gameMode?.isDestroying != false) return false
        val crosshair = mc.hitResult
        val crosshairEntity = mc.crosshairPickEntity
        val cameraYaw = self.yRot
        val cameraPitch = self.xRot
        self.yRot = SilentAim.sentYaw(self)
        self.xRot = SilentAim.sentPitch(self)
        mc.hitResult = hit
        mc.crosshairPickEntity = null
        acting = true
        try {
            mc.startUseItem()
        } finally {
            acting = false
            self.yRot = cameraYaw
            self.xRot = cameraPitch
            mc.hitResult = crosshair
            mc.crosshairPickEntity = crosshairEntity
        }
        return true
    }
}
