package com.ashyaddon.features.combat

import com.ashyaddon.Categories
import com.ashyaddon.events.MoveInputEvent
import com.ashyaddon.features.movement.KeepSprint
import com.odtheking.odin.clickgui.settings.impl.BooleanSetting
import com.odtheking.odin.clickgui.settings.impl.NumberSetting
import com.odtheking.odin.events.core.on
import com.odtheking.odin.events.core.onReceive
import com.odtheking.odin.features.Module
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket
import net.minecraft.util.Mth
import net.minecraft.world.effect.MobEffects
import net.minecraft.world.entity.player.Input
import kotlin.math.hypot

object JumpReset : Module(
    name = "(A) Jump Reset",
    category = Categories.COMBAT,
    description = "Jumps as a hit lands so you get knocked back less."
) {
    private val chance by NumberSetting("Chance", 85.0, 1.0..100.0, 1.0, desc = "How often it takes the jump. Below a hundred it skips some, the way a person does.", unit = "%")
    private val inCombatOnly by BooleanSetting("In Combat Only", true, desc = "Only jumps while you are attacking, not when a mob catches you walking.")

    private const val MIN_GAIN = 0.03
    private const val MIN_UPWARD = 0.3
    // horizontal boost of a sprint jump
    private const val SPRINT_BOOST = 0.2

    private var pending = false
    private var kbX = 0.0
    private var kbZ = 0.0

    init {
        onReceive<ClientboundSetEntityMotionPacket> {
            if (id() != mc.player?.id) return@onReceive
            val knockback = movement()
            if (knockback.y < MIN_UPWARD) return@onReceive
            kbX = knockback.x
            kbZ = knockback.z
            pending = true
        }

        on<MoveInputEvent> {
            if (!pending) return@on
            pending = false
            val current = input.keyPresses
            val player = mc.player ?: return@on
            if (current.jump() || !player.onGround() || !player.isSprinting || player.isPassenger || player.isInWater || player.isInLava ||
                player.onClimbable() || player.abilities.flying || player.hasEffect(MobEffects.JUMP_BOOST)) return@on
            if (inCombatOnly && !KeepSprint.inCombat()) return@on
            if (gain(player.yRot) < MIN_GAIN) return@on
            if (chance < 100.0 && Math.random() * 100.0 >= chance) return@on
            input.keyPresses = Input(current.forward(), current.backward(), current.left(), current.right(), true, current.shift(), current.sprint())
        }
    }

    /** Fraction of the knockback the sprint jump's forward boost cancels. */
    private fun gain(yaw: Float): Double {
        val kb = hypot(kbX, kbZ)
        if (kb < 1.0E-6) return 0.0
        val radians = Math.toRadians(yaw.toDouble())
        val x = kbX - Mth.sin(radians) * SPRINT_BOOST
        val z = kbZ + Mth.cos(radians) * SPRINT_BOOST
        return (kb - hypot(x, z)) / kb
    }
}
