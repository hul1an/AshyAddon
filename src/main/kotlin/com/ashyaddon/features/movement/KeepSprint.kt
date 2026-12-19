package com.ashyaddon.features.movement

import com.ashyaddon.Categories
import com.odtheking.odin.clickgui.settings.impl.NumberSetting
import com.odtheking.odin.features.Module
import net.minecraft.util.Mth
import net.minecraft.world.entity.player.Player
import kotlin.math.abs
import kotlin.math.atan2

object KeepSprint : Module(
    name = "(A) Keep Sprint",
    category = Categories.MOVEMENT,
    description = "Keeps your momentum and sprint after hitting an entity. Skips a slowdown the server expects, so it is a ban risk."
) {
    private val maxCurve by NumberSetting("Max Curve", 30.0, 0.0..90.0, 5.0, desc = "How far you can turn and still keep sprinting.", unit = "°")

    fun inCombat() = mc.player != null && mc.options.keyAttack.isDown

    /** Whether the sprint hit should keep the sprint and skip the 0.6 slowdown. */
    @JvmStatic
    fun keeps(player: Player): Boolean {
        if (!enabled || player !== mc.player || !inCombat()) return false
        val motion = player.deltaMovement
        if (motion.horizontalDistanceSqr() < 1.0E-4) return true
        val moving = Math.toDegrees(atan2(motion.z, motion.x)).toFloat() - 90f
        return abs(Mth.wrapDegrees(moving - player.yRot)) <= maxCurve
    }
}
