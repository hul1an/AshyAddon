package com.ashyaddon.features.combat

import com.ashyaddon.Categories
import com.ashyaddon.events.TickStartEvent
import com.ashyaddon.utils.KeyState
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Module
import net.minecraft.world.phys.EntityHitResult

/** Ashfall timed this off its aura's next hit; here it follows your own attack on an entity. */
object WTap : Module(
    name = "(A) W-Tap",
    category = Categories.COMBAT,
    description = "Drops sprint for a tick before each hit, for full knockback."
) {
    private var ticksHeld = 0
    private var suppressing = false

    init {
        on<TickStartEvent> {
            val self = mc.player
            val hitDue = mc.options.keyAttack.isDown && mc.hitResult is EntityHitResult
            when {
                self == null || mc.level == null || mc.gui.screen() != null || !self.isSprinting || !hitDue -> {
                    release()
                    ticksHeld = 0
                }
                ticksHeld >= 1 -> release()
                else -> {
                    mc.options.keyUp.isDown = false
                    suppressing = true
                    ticksHeld++
                }
            }
        }
    }

    private fun release() {
        if (!suppressing) return
        suppressing = false
        KeyState.restore(mc, mc.options.keyUp, false)
    }

    override fun onDisable() {
        super.onDisable()
        release()
        ticksHeld = 0
    }
}
