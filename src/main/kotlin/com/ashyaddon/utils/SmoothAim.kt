package com.ashyaddon.utils

import net.minecraft.client.player.LocalPlayer
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.decoration.ArmorStand
import net.minecraft.world.phys.Vec3
import kotlin.math.atan2
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.roundToInt

/** Turns the camera every frame like a mouse would: eased in and out, in whole mouse steps. [time] is roughly how many seconds a turn takes. */
class SmoothAim(private val time: () -> Double) {
    private class Axis {
        private var speed = 0.0
        private var owed = 0.0

        fun stop() {
            speed = 0.0
            owed = 0.0
        }

        /** How far to turn this frame with [error] degrees to go: a spring that never overshoots. */
        fun step(error: Double, seconds: Double, time: Double, mouseStep: Double): Double {
            val stiff = 2 / time
            val left = error - owed
            val pull = speed + stiff * left
            val fade = exp(-stiff * seconds)
            speed = (speed - stiff * pull * seconds) * fade
            val limit = MAX_SPEED * seconds
            owed += (left - (left + pull * seconds) * fade).coerceIn(-limit, limit)
            val turn = (owed / mouseStep).roundToInt() * mouseStep
            owed -= turn
            return turn
        }
    }

    private val yaw = Axis()
    private val pitch = Axis()
    private var target: Entity? = null
    private var spot: Vec3? = null
    private var heading: Float? = null
    private var lastNanos = 0L

    /** A pitch to flick to whatever else it's following, like for a look straight up. */
    var tilt: Float? = null

    fun at(entity: Entity) {
        target = entity
        spot = null
        heading = null
    }

    /** Someone who'd be standing at [feet]. */
    fun at(feet: Vec3) {
        target = null
        spot = feet
        heading = null
    }

    fun along(yaw: Float) {
        target = null
        spot = null
        heading = yaw
    }

    fun stop() {
        target = null
        spot = null
        heading = null
        yaw.stop()
        pitch.stop()
    }

    fun frame(self: LocalPlayer, partialTick: Float) {
        val now = System.nanoTime()
        val seconds = ((now - lastNanos) / 1.0E9).coerceAtMost(0.05)
        lastNanos = now
        val error = target?.let { toTarget(self, it.getPosition(partialTick), it.bbWidth, it.bbHeight, partialTick, it is ArmorStand) }
            ?: spot?.let { toTarget(self, it, 0.6f, 1.8f, partialTick) }
            ?: heading?.let { doubleArrayOf(RotationUtils.wrapDegrees(it - self.yRot).toDouble(), (WALK_PITCH - self.xRot).toDouble()) }
            ?: if (tilt != null) doubleArrayOf(0.0, 0.0) else return
        val mouseStep = RotationUtils.gcd().toDouble()
        val turnYaw = yaw.step(error[0], seconds, time(), mouseStep)
        val tilt = tilt
        val turnPitch = if (tilt == null) pitch.step(error[1], seconds, time(), mouseStep) else pitch.step((tilt - self.xRot).toDouble(), seconds, TILT_TIME, mouseStep)
        // what the mouse calls; it scales by 0.15
        if (turnYaw != 0.0 || turnPitch != 0.0) self.turn(turnYaw / 0.15, turnPitch / 0.15)
    }

    /** How far the crosshair is off the middle part of a target; nothing while it's anywhere on it, so a close target doesn't shake the aim. */
    private fun toTarget(self: LocalPlayer, feet: Vec3, width: Float, height: Float, partialTick: Float, headOnly: Boolean = false): DoubleArray {
        val eye = self.getEyePosition(partialTick)
        // an armor stand that shows a head usually has the rest of it in the ground
        val high = RotationUtils.look(eye, feet.add(0.0, height * (if (headOnly) 0.95 else 0.75), 0.0))
        val low = RotationUtils.look(eye, feet.add(0.0, height * (if (headOnly) 0.75 else 0.35), 0.0))
        val slack = Math.toDegrees(atan2(width * 0.25, hypot(feet.x - eye.x, feet.z - eye.z)))
        return doubleArrayOf(
            outside(RotationUtils.wrapDegrees(high[0] - self.yRot).toDouble(), slack),
            self.xRot.coerceIn(high[1], low[1]).toDouble() - self.xRot
        )
    }

    private fun outside(error: Double, slack: Double) = error - error.coerceIn(-slack, slack)

    private companion object {
        const val MAX_SPEED = 600.0
        const val WALK_PITCH = 12f
        const val TILT_TIME = 0.1
    }
}
