package com.ashyaddon.features.combat

import com.ashyaddon.Categories
import com.ashyaddon.features.misc.AntiBot
import com.ashyaddon.utils.Places
import com.ashyaddon.utils.RotationUtils
import com.odtheking.odin.clickgui.settings.impl.BooleanSetting
import com.odtheking.odin.clickgui.settings.impl.NumberSetting
import com.odtheking.odin.events.TickEvent
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Module
import net.minecraft.client.player.LocalPlayer
import net.minecraft.world.entity.player.Player
import net.minecraft.world.phys.Vec3
import kotlin.math.roundToInt

object AimAssist : Module(
    name = "(A) Aim Assist",
    category = Categories.COMBAT,
    description = "Pulls your aim towards the nearest enemy."
) {
    private val horizontalSpeed by NumberSetting("Horizontal Speed", 3.0, 0.0..10.0, 0.1, desc = "How hard your aim is pulled left and right. Higher snaps faster.")
    private val verticalSpeed by NumberSetting("Vertical Speed", 2.0, 0.0..10.0, 0.1, desc = "How hard your aim is pulled up and down. Higher snaps faster.")
    private val smoothing by NumberSetting("Smoothing", 50.0, 0.0..100.0, 1.0, desc = "Eases the pull in as your aim gets close to the target.")
    private val range by NumberSetting("Range", 4.5, 3.0..8.0, 0.1, desc = "How far away someone can be and still be aimed at.", unit = "m")
    private val fov by NumberSetting("FOV", 90.0, 30.0..180.0, 1.0, desc = "How wide a cone in front of you counts. Someone outside it is ignored.", unit = "°")
    private val requireAttack by BooleanSetting("Only While Attacking", true, desc = "Only pulls your aim while you are holding the attack key.")
    private val requireLos by BooleanSetting("Require Line Of Sight", true, desc = "Ignores anyone behind a wall.")

    private var yawRemainder = 0f
    private var pitchRemainder = 0f

    init {
        on<TickEvent.End> {
            val player = mc.player
            val target = if (player == null || mc.gui.screen() != null || Places.inTown() || (requireAttack && !mc.options.keyAttack.isDown)) null else findTarget(player)
            if (player == null || target == null) return@on resetRemainders()
            val eye = player.eyePosition
            val box = target.boundingBox
            val height = box.maxY - box.minY
            val aimY = eye.y.coerceIn(box.minY + height * 0.35, box.minY + height * 0.75)
            val look = RotationUtils.look(eye, Vec3((box.minX + box.maxX) * 0.5, aimY, (box.minZ + box.maxZ) * 0.5))
            var yawDelta = RotationUtils.wrapDegrees(look[0] - player.yRot) * factor(horizontalSpeed)
            var pitchDelta = (look[1] - player.xRot) * factor(verticalSpeed)
            yawDelta *= 0.88f + Math.random().toFloat() * 0.24f
            pitchDelta *= 0.88f + Math.random().toFloat() * 0.24f
            val gcd = RotationUtils.gcd()
            if (gcd > 0f) {
                val accumulatedYaw = yawDelta + yawRemainder
                val accumulatedPitch = pitchDelta + pitchRemainder
                yawDelta = (accumulatedYaw / gcd).roundToInt() * gcd
                pitchDelta = (accumulatedPitch / gcd).roundToInt() * gcd
                yawRemainder = accumulatedYaw - yawDelta
                pitchRemainder = accumulatedPitch - pitchDelta
            }
            if (horizontalSpeed == 0.0) yawDelta = 0f.also { yawRemainder = 0f }
            if (verticalSpeed == 0.0) pitchDelta = 0f.also { pitchRemainder = 0f }
            player.yRot += yawDelta
            player.xRot = (player.xRot + pitchDelta).coerceIn(-90f, 90f)
        }
    }

    private fun factor(speed: Double): Float {
        if (speed <= 0.0) return 0f
        return (speed * 0.1 * (1.0 - smoothing / 125.0)).coerceIn(0.0, 1.0).toFloat()
    }

    private fun findTarget(player: LocalPlayer): Player? {
        val level = mc.level ?: return null
        val eye = player.eyePosition
        return level.players().filter { it !== player && it.isAlive && !AntiBot.isTeammate(it) && !AntiBot.isBot(it) }
            .map { it to candidateDistance(it, eye, player) }
            .filter { it.second < Double.MAX_VALUE }
            .minByOrNull { it.second }?.first
    }

    private fun candidateDistance(entity: Player, eye: Vec3, player: LocalPlayer): Double {
        val box = entity.boundingBox
        val distance = eye.distanceTo(RotationUtils.closestPoint(box, eye))
        if (distance > range) return Double.MAX_VALUE
        val look = RotationUtils.look(eye, box.center)
        if (RotationUtils.angleBetween(look[0], look[1], player.yRot, player.xRot) > fov / 2.0) return Double.MAX_VALUE
        if (requireLos && !player.hasLineOfSight(entity)) return Double.MAX_VALUE
        return distance
    }

    private fun resetRemainders() {
        yawRemainder = 0f
        pitchRemainder = 0f
    }

    override fun onDisable() {
        super.onDisable()
        resetRemainders()
    }
}
