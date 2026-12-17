package com.ashyaddon.features.movement

import com.ashyaddon.Categories
import com.ashyaddon.events.MoveInputEvent
import com.ashyaddon.events.TickStartEvent
import com.ashyaddon.utils.ashyMessage
import com.odtheking.odin.events.core.on
import com.odtheking.odin.events.core.onReceive
import com.odtheking.odin.features.Module
import net.minecraft.client.player.LocalPlayer
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket
import net.minecraft.util.Mth
import net.minecraft.world.entity.player.Input
import net.minecraft.world.phys.Vec2
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sqrt

/** Picks the key combination each tick whose push cancels the most of your speed, then holds still. */
object FullStop : Module(
    name = "(A) Full Stop",
    category = Categories.MOVEMENT,
    description = "Attempts to instantly stop player momentum. Turns itself off when you take knockback or get moved."
) {
    private const val STOP_FLOOR = 0.01
    private const val MAX_STOPPING_TICKS = 60
    private const val AIR_ACCEL = 0.02
    private const val INPUT_FRICTION = 0.98
    private const val SNEAKING_SPEED = 0.3
    private const val SPRINT_MULTIPLIER = 1.3
    private val DIRECTIONS = arrayOf(intArrayOf(0, 0), intArrayOf(0, 1), intArrayOf(0, -1), intArrayOf(1, 0), intArrayOf(-1, 0),
        intArrayOf(1, 1), intArrayOf(1, -1), intArrayOf(-1, 1), intArrayOf(-1, -1))

    private var stopping = false
    private var stoppingTicks = 0

    init {
        on<TickStartEvent> {
            val player = mc.player ?: return@on toggle()
            if (player.isDeadOrDying) return@on toggle()
            if (!stopping) return@on
            stoppingTicks++
            val velocity = player.deltaMovement
            if (hypot(velocity.x, velocity.z) < STOP_FLOOR || stoppingTicks >= MAX_STOPPING_TICKS) stopping = false
        }
        on<MoveInputEvent> {
            val player = mc.player ?: return@on
            if (!stopping) {
                input.keyPresses = Input.EMPTY
                input.moveVector = Vec2.ZERO
                return@on
            }
            val best = bestCounter(player)
            input.keyPresses = Input(best[1] > 0, best[1] < 0, best[0] > 0, best[0] < 0, false, best[2] != 0, false)
            input.moveVector = Vec2(best[0].toFloat(), best[1].toFloat()).normalized()
        }
        onReceive<ClientboundPlayerPositionPacket> { letGo("You got moved, let go.") }
        onReceive<ClientboundSetEntityMotionPacket> {
            if (id == mc.player?.id) letGo("Took knockback, let go.")
        }
    }

    override fun onEnable() {
        stopping = true
        stoppingTicks = 0
        super.onEnable()
    }

    private fun letGo(reason: String) {
        if (!enabled) return
        mc.execute {
            ashyMessage(reason)
            if (enabled) toggle()
        }
    }

    /** Strafe, forward and sneak (1 or 0) for the push that leaves the least horizontal speed. */
    private fun bestCounter(player: LocalPlayer): IntArray {
        val full = (if (player.onGround()) walkSpeed(player) else AIR_ACCEL) * INPUT_FRICTION
        val yaw = Math.toRadians(player.yRot.toDouble())
        val sin = Mth.sin(yaw).toDouble()
        val cos = Mth.cos(yaw).toDouble()
        val vx = player.deltaMovement.x
        val vz = player.deltaMovement.z
        val crouched = player.isCrouching
        var best = intArrayOf(0, 0, 0)
        var bestError = vx * vx + vz * vz
        for (direction in DIRECTIONS) {
            if (direction[0] == 0 && direction[1] == 0) continue
            for (gear in 0..1) {
                val length = sqrt((direction[0] * direction[0] + direction[1] * direction[1]).toDouble())
                val accel = min((if (gear == 1 && crouched) full * SNEAKING_SPEED else full) * length, full / INPUT_FRICTION)
                val strafe = direction[0] / length * accel
                val forward = direction[1] / length * accel
                val x = vx + strafe * cos - forward * sin
                val z = vz + forward * cos + strafe * sin
                val error = x * x + z * z
                if (error < bestError) {
                    bestError = error
                    best = intArrayOf(direction[0], direction[1], gear)
                }
            }
        }
        return best
    }

    private fun walkSpeed(player: LocalPlayer) = if (player.isSprinting) player.speed / SPRINT_MULTIPLIER else player.speed.toDouble()
}
