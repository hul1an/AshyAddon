package com.ashyaddon.features.movement

import com.ashyaddon.Categories
import com.ashyaddon.events.MoveInputEvent
import com.odtheking.odin.clickgui.settings.impl.BooleanSetting
import com.odtheking.odin.clickgui.settings.impl.NumberSetting
import com.odtheking.odin.events.TickEvent
import com.odtheking.odin.events.core.on
import com.odtheking.odin.events.core.onReceive
import com.odtheking.odin.features.Module
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket
import net.minecraft.util.Mth
import net.minecraft.world.entity.player.Input
import net.minecraft.world.phys.Vec3
import kotlin.math.sqrt

/** Knockback reduction that only presses keys: picks the movement keys that cancel the push best each tick. */
object Velocity : Module(
    name = "(A) Velocity",
    category = Categories.MOVEMENT,
    description = "Reduces knockback."
) {
    private val stayGrounded by BooleanSetting("Stay Grounded", true, desc = "Holds off your jump for a moment after a hit so you can steer against the knockback.")
    private val counterStrafe by BooleanSetting("Counter Strafe", true, desc = "Pushes back against the knockback so you keep your footing.")
    private val closeIn by NumberSetting("Close In", 60.0, 0.0..100.0, 5.0, desc = "When you keep getting hit, walks you back toward the attacker at this % of sprint speed. 0 just stops the push.", unit = "%")
    private val duration by NumberSetting("Duration", 10, 1..30, 1, desc = "How many ticks after a hit this keeps working.", unit = "t")

    private const val MIN_HORIZONTAL_KB = 0.05
    private const val WINDOW_END_SPEED = 0.06
    private const val COMBO_WINDOW = 20
    private const val AIR_ACCEL = 0.02f
    private const val AIR_ACCEL_SPRINTING = 0.026f
    private const val SPRINT_MULTIPLIER = 1.3f
    private const val SPRINT_TRAVEL = 0.28
    private val DIRECTIONS = arrayOf(
        floatArrayOf(0f, 0f), floatArrayOf(0f, 1f), floatArrayOf(0f, -1f), floatArrayOf(1f, 0f), floatArrayOf(-1f, 0f),
        floatArrayOf(1f, 1f), floatArrayOf(1f, -1f), floatArrayOf(-1f, 1f), floatArrayOf(-1f, -1f)
    )

    private var ticksLeft = 0
    private var groundTicks = 0
    private var ticksSinceKb = Int.MAX_VALUE
    private var comboHits = 0
    private var kbDirX = 0.0
    private var kbDirZ = 0.0

    init {
        onReceive<ClientboundSetEntityMotionPacket> {
            if (id() == mc.player?.id) mc.execute { onKnockback(movement()) }
        }

        on<MoveInputEvent> {
            if (ticksLeft <= 0 && groundTicks <= 0) return@on
            val player = mc.player ?: return@on
            if (player.isPassenger || !player.isAlive) {
                ticksLeft = 0
                groundTicks = 0
                return@on
            }
            val current = input.keyPresses
            val jump = current.jump() && (!stayGrounded || groundTicks <= 0)
            // the player steering takes over
            if (current.forward() || current.backward() || current.left() || current.right()) ticksLeft = 0
            if (ticksLeft <= 0 || !counterStrafe) {
                if (jump != current.jump()) input.keyPresses = Input(current.forward(), current.backward(), current.left(), current.right(), jump, current.shift(), current.sprint())
                return@on
            }
            val velocity = player.deltaMovement
            val close = closingSpeed()
            val targetX = -kbDirX * close
            val targetZ = -kbDirZ * close
            val yaw = Math.toRadians(player.yRot.toDouble())
            val sin = Mth.sin(yaw)
            val cos = Mth.cos(yaw)
            val walk = if (player.isSprinting) player.speed / SPRINT_MULTIPLIER else player.speed
            var best = DIRECTIONS[0]
            var bestError = Double.MAX_VALUE
            for (direction in DIRECTIONS) {
                val sprints = direction[1] > 0f
                val accel = if (player.onGround()) (if (sprints) walk * SPRINT_MULTIPLIER else walk) else (if (sprints) AIR_ACCEL_SPRINTING else AIR_ACCEL)
                val length = sqrt(direction[0] * direction[0] + direction[1] * direction[1]).toDouble()
                val strafe = if (length == 0.0) 0.0 else direction[0] / length * accel
                val forward = if (length == 0.0) 0.0 else direction[1] / length * accel
                val errorX = velocity.x + (strafe * cos - forward * sin) - targetX
                val errorZ = velocity.z + (forward * cos + strafe * sin) - targetZ
                val error = errorX * errorX + errorZ * errorZ
                if (error < bestError) {
                    bestError = error
                    best = direction
                }
            }
            val forward = best[1] > 0f
            input.keyPresses = Input(forward, best[1] < 0f, best[0] > 0f, best[0] < 0f, jump, current.shift(), forward || current.sprint())
        }

        on<TickEvent.End> {
            val player = mc.player ?: return@on
            if (groundTicks > 0) groundTicks--
            if (ticksSinceKb < Int.MAX_VALUE) ticksSinceKb++
            if (ticksLeft <= 0) return@on
            ticksLeft--
            val velocity = player.deltaMovement
            val outward = velocity.x * kbDirX + velocity.z * kbDirZ
            if (outward < WINDOW_END_SPEED && (player.onGround() || closingSpeed() <= 0.0)) ticksLeft = 0
        }
    }

    private fun onKnockback(knockback: Vec3) {
        val horizontal = sqrt(knockback.x * knockback.x + knockback.z * knockback.z)
        if (horizontal < MIN_HORIZONTAL_KB || mc.player == null) return
        comboHits = if (ticksSinceKb <= COMBO_WINDOW) comboHits + 1 else 1
        ticksSinceKb = 0
        ticksLeft = duration
        groundTicks = duration
        kbDirX = knockback.x / horizontal
        kbDirZ = knockback.z / horizontal
    }

    private fun closingSpeed() = if (comboHits < 2) 0.0 else SPRINT_TRAVEL * (closeIn / 100.0)

    override fun onDisable() {
        super.onDisable()
        ticksLeft = 0
        groundTicks = 0
    }
}
