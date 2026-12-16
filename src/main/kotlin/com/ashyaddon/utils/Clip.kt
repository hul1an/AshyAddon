package com.ashyaddon.utils

import com.odtheking.odin.OdinMod.mc
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket
import kotlin.math.cos
import kotlin.math.sin

/** Instant teleports for Housing, where the server accepts a single long move. */
object Clip {
    fun vertical(blocks: Double): Boolean = to(0.0, blocks, 0.0)

    fun horizontal(blocks: Double): Boolean {
        val player = mc.player ?: return false
        val yaw = Math.toRadians(player.yRot.toDouble())
        return to(-sin(yaw) * blocks, 0.0, cos(yaw) * blocks)
    }

    private fun to(dx: Double, dy: Double, dz: Double): Boolean {
        val player = mc.player ?: return false
        val connection = mc.connection ?: return false
        val x = player.x + dx
        val y = player.y + dy
        val z = player.z + dz
        player.setPos(x, y, z)
        connection.send(ServerboundMovePlayerPacket.Pos(x, y, z, player.onGround(), player.horizontalCollision))
        return true
    }
}
