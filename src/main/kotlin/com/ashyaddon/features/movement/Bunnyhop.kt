package com.ashyaddon.features.movement

import com.ashyaddon.Categories
import com.ashyaddon.events.MoveInputEvent
import com.odtheking.odin.clickgui.settings.RenderableSetting.Companion.withDependency
import com.odtheking.odin.clickgui.settings.impl.BooleanSetting
import com.odtheking.odin.clickgui.settings.impl.NumberSetting
import com.odtheking.odin.events.TickEvent
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Module
import net.minecraft.world.effect.MobEffects
import net.minecraft.world.entity.player.Input
import kotlin.math.sqrt

object Bunnyhop : Module(
    name = "(A) Bunnyhop",
    category = Categories.MOVEMENT,
    description = "Auto sprint-jumps for you."
) {
    private val autoJump by BooleanSetting("Auto Jump", true, desc = "Jumps for you as soon as you land, so you keep bouncing.")
    private val holdSprint by BooleanSetting("Hold Sprint", true, desc = "Keeps sprinting between hops without you holding the key.")
    private val lowHop by BooleanSetting("Low Hop", false, desc = "Cuts your jump short so you land sooner and keep more speed. No real jump is that low, so it is a ban risk.")
    private val hopHeight by NumberSetting("Hop Height", 1.25, 0.2..1.25, 0.05, desc = "How high you hop. Lower is faster; the top of the range is a normal jump.", unit = " blocks")
        .withDependency { lowHop }

    // vanilla jump: 0.42 up, peaks at 1.25 blocks
    private const val JUMP_VELOCITY = 0.42
    private var wasOnGround = true

    init {
        on<MoveInputEvent> {
            val player = mc.player ?: return@on
            val keys = input.keyPresses
            val forward = keys.forward() && !keys.backward()
            val sprint = keys.sprint() || (holdSprint && !player.hasEffect(MobEffects.BLINDNESS))
            val context = forward && !keys.shift() && !player.isPassenger && !player.abilities.flying && !player.isInWater &&
                !player.isInLava && !player.onClimbable() && !KeepSprint.inCombat()
            var jump = keys.jump() || (autoJump && context && player.onGround() && player.isSprinting)
            // vanilla holds the next jump 10 ticks after landing while the key stays down
            if (autoJump && context && player.noJumpDelay > 1) jump = false
            if (sprint != keys.sprint() || jump != keys.jump()) {
                input.keyPresses = Input(keys.forward(), keys.backward(), keys.left(), keys.right(), jump, keys.shift(), sprint)
            }
        }

        on<TickEvent.End> {
            val player = mc.player ?: return@on
            val motion = player.deltaMovement
            if (lowHop && wasOnGround && !player.onGround() && motion.y > JUMP_VELOCITY - 0.05) {
                player.setDeltaMovement(motion.x, JUMP_VELOCITY * sqrt(hopHeight / 1.25), motion.z)
            }
            wasOnGround = player.onGround()
        }
    }
}
