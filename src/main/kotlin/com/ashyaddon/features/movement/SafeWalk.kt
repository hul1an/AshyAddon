package com.ashyaddon.features.movement

import com.ashyaddon.Categories
import com.ashyaddon.events.MoveInputEvent
import com.ashyaddon.utils.MoveFix
import com.odtheking.odin.clickgui.settings.impl.BooleanSetting
import com.odtheking.odin.clickgui.settings.impl.NumberSetting
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Module
import net.minecraft.client.player.LocalPlayer
import net.minecraft.core.BlockPos
import net.minecraft.util.Mth
import net.minecraft.world.entity.player.Input
import net.minecraft.world.item.BlockItem
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec2

object SafeWalk : Module(
    name = "(A) Safe Walk",
    category = Categories.MOVEMENT,
    description = "Crouches for you at an edge so you can't walk off."
) {
    private val blocksOnly by BooleanSetting("Blocks Only", true, desc = "Only while you are holding blocks, so it stays out of the way everywhere else.")
    private val tolerance by NumberSetting("Edge Tolerance", 0.15, 0.05..0.3, 0.01, desc = "How far in from the edge you may stand before it crouches. Lower lets you lean further out.", unit = " blocks")

    private const val MIN_SNEAK_TICKS = 2
    private const val HALF_WIDTH = 0.3
    private var sneaking = false
    private var sneakTicks = 0
    private val at = BlockPos.MutableBlockPos()

    init {
        on<MoveInputEvent> {
            val player = mc.player ?: return@on
            val level = mc.level ?: return@on
            val keys = input.keyPresses
            if (keys.shift()) return@on letGo()
            if (!player.onGround() || keys.jump() || player.isPassenger || player.abilities.flying || player.isInWater || player.isInLava || player.onClimbable()) return@on letGo()
            if (blocksOnly && player.mainHandItem.item !is BlockItem) return@on letGo()
            var edge = atEdge(level, player, keys)
            if (sneaking && ++sneakTicks < MIN_SNEAK_TICKS) edge = true
            if (!edge) return@on letGo()
            if (!sneaking) {
                sneaking = true
                sneakTicks = 0
            }
            input.keyPresses = Input(keys.forward(), keys.backward(), keys.left(), keys.right(), keys.jump(), true, keys.sprint())
        }
    }

    private fun letGo() {
        sneaking = false
        sneakTicks = 0
    }

    private fun atEdge(level: Level, player: LocalPlayer, keys: Input): Boolean {
        val motion = player.deltaMovement
        var dx = motion.x
        var dz = motion.z
        val forward = MoveFix.impulse(keys.forward(), keys.backward())
        val strafe = MoveFix.impulse(keys.left(), keys.right())
        if (forward != 0f || strafe != 0f) {
            val keyed = Vec2(strafe, forward).normalized()
            val speed = player.speed
            val yaw = Math.toRadians(player.yRot.toDouble())
            val sin = Mth.sin(yaw)
            val cos = Mth.cos(yaw)
            dx += keyed.x * speed * cos - keyed.y * speed * sin
            dz += keyed.y * speed * cos + keyed.x * speed * sin
        }
        val nextX = player.x + dx
        val nextZ = player.z + dz
        val below = Mth.floor(player.boundingBox.minY - 0.01)
        val inset = HALF_WIDTH - tolerance
        val x1 = Mth.floor(nextX - inset)
        val x2 = Mth.floor(nextX + inset)
        val z1 = Mth.floor(nextZ - inset)
        val z2 = Mth.floor(nextZ + inset)
        return !floorAt(level, x1, below, z1) && !floorAt(level, x1, below, z2) && !floorAt(level, x2, below, z1) && !floorAt(level, x2, below, z2)
    }

    private fun floorAt(level: Level, x: Int, y: Int, z: Int): Boolean {
        at.set(x, y, z)
        return !level.getBlockState(at).getCollisionShape(level, at).isEmpty
    }
}
