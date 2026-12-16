package com.ashyaddon.utils

import com.odtheking.odin.OdinMod.mc
import net.minecraft.world.phys.Vec3
import kotlin.math.min

/** One claimant's smoothed, sensitivity-snapped server-side aim. */
class EasedAim(private val claimant: Any) {
    private val carry = FloatArray(2)
    private var aiming = false

    fun step(eye: Vec3, point: Vec3, fromYaw: Float, fromPitch: Float, speed: Float = SPEED): Boolean {
        val want = RotationUtils.look(eye, point)
        val factor = min(1f, speed * (0.85f + Math.random().toFloat() * 0.3f))
        val maxTurn = MAX_TURN * speed / SPEED
        val toYaw = fromYaw + RotationUtils.wrapDegrees(want[0] - fromYaw) * factor
        val toPitch = fromPitch + (want[1] - fromPitch) * factor
        val next = RotationUtils.snapStep(fromYaw, fromPitch, toYaw, toPitch, maxTurn, maxTurn * 0.6f, carry)
        aiming = SilentAim.set(next[0], next[1], claimant, true)
        return aiming
    }

    fun release() {
        if (aiming) {
            SilentAim.release(claimant)
            aiming = false
            mc.player?.let { player ->
                val shift = RotationUtils.continuous(player, player.yRot) - player.yRot
                if (shift != 0f) {
                    player.yRot += shift
                    player.yRotO += shift
                }
            }
        }
        carry[0] = 0f
        carry[1] = 0f
    }

    private companion object {
        const val SPEED = 0.4f
        const val MAX_TURN = 30f
    }
}
