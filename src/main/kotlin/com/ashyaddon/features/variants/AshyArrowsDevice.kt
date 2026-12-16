package com.ashyaddon.features.variants

import com.ashyaddon.events.TickStartEvent
import com.ashyaddon.events.WorldChangeEvent
import com.ashyaddon.utils.RotationUtils
import com.ashyaddon.utils.SilentAim
import com.ashyaddon.utils.SilentSwap
import com.odtheking.odin.clickgui.settings.impl.BooleanSetting
import com.odtheking.odin.clickgui.settings.impl.StringSetting
import com.odtheking.odin.events.BlockUpdateEvent
import com.odtheking.odin.events.MessageEvent
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Category
import com.odtheking.odin.features.Module
import com.odtheking.odin.utils.noControlCodes
import com.odtheking.odin.utils.skyblock.dungeon.DungeonUtils
import net.minecraft.client.player.LocalPlayer
import net.minecraft.network.protocol.game.ServerboundUseItemPacket
import net.minecraft.world.InteractionHand
import net.minecraft.world.level.GameType
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.phys.Vec3
import kotlin.math.atan2
import kotlin.math.sqrt

/**
 * The P4 arrows device lights one of nine wall targets at a time. A Terminator's three arrows hit two neighbours,
 * so it aims between the lit target and the neighbour still worth hitting, and fires the moment one lights.
 */
object AshyArrowsDevice : Module(
    name = "Ashy Arrows Device",
    category = Category.BOSS,
    description = "Shoots the arrows device targets for you while you stand on the plate."
) {
    private val bow by StringSetting("Bow", "Terminator", 64, desc = "The bow it waits for you to hold. Part of the name is enough.", placeholder = "")
    private val dungeonsOnly by BooleanSetting("Dungeons Only", true, desc = "Only works in floor seven's boss arena.")

    private data class Cell(val x: Int, val y: Int)
    private data class AimPoint(val aimX: Int, val y: Int, val left: Int, val right: Int)

    private val ROWS = intArrayOf(126, 128, 130)
    private val COLS = intArrayOf(68, 66, 64)
    private const val WALL_Z = 50
    private val AIM_POINTS = ROWS.flatMap { y -> (0 until COLS.size - 1).map { AimPoint((COLS[it] + COLS[it + 1]) / 2, y, COLS[it], COLS[it + 1]) } }
    private val EMERALD_CELLS = ROWS.flatMap { y -> COLS.map { Cell(it, y) } }.toSet()
    private val DEVICE_COMPLETE = Regex("^(.{1,16}) completed a device! \\((\\d)/(\\d)\\)$")
    private val ATTACK_SPEED = Regex("Attack Speed: \\+?(\\d+)")
    private const val MIN_SHOT_GAP_MS = 250L
    private const val RESHOOT_MS = 1000L

    // 2: not shot yet, 1: a neighbour was hit, 0: done
    private val scores = HashMap<Cell, Int>()
    private val emeraldSpawned = HashSet<Cell>()
    private var pendingAim: AimPoint? = null
    private var pendingShotAt: Long? = null
    private var lastShot = 0L
    private var deviceDone = false
    private var rotated = false
    private var releaseInTicks = 0

    init {
        on<BlockUpdateEvent> {
            val player = mc.player ?: return@on
            if (!onDevice(player) || deviceDone || pos.z != WALL_Z) return@on
            val key = Cell(pos.x, pos.y)
            if (key !in EMERALD_CELLS) return@on
            when {
                updated.block == Blocks.EMERALD_BLOCK -> {
                    emeraldSpawned.add(key)
                    val adjacent = adjacentAimPoints(pos.x, pos.y).maxByOrNull { score(if (it.left == pos.x) it.right else it.left, pos.y) } ?: return@on
                    pendingAim = adjacent
                    pendingShotAt = null
                    if (System.currentTimeMillis() - lastShot >= MIN_SHOT_GAP_MS) {
                        shoot(player, adjacent, 2)
                        pendingShotAt = lastShot
                    }
                }
                updated.block == Blocks.DYED_TERRACOTTA.blue() && key in emeraldSpawned -> {
                    emeraldSpawned.remove(key)
                    scores[key] = 0
                    for (aim in adjacentAimPoints(pos.x, pos.y)) {
                        val neighbourX = if (aim.left == pos.x) aim.right else aim.left
                        if (score(neighbourX, pos.y) == 2) scores[Cell(neighbourX, pos.y)] = 1
                        if (aim == pendingAim) {
                            pendingAim = null
                            pendingShotAt = null
                        }
                    }
                }
            }
        }
        on<MessageEvent.Chat> {
            val player = mc.player ?: return@on
            if (!onDevice(player) || deviceDone || !holdingBow(player)) return@on
            val match = DEVICE_COMPLETE.find(message.noControlCodes) ?: return@on
            if (match.groupValues[1] == player.name.string) deviceDone = true
        }
        on<TickStartEvent> {
            if (rotated && --releaseInTicks <= 0) {
                rotated = false
                SilentAim.release(this@AshyArrowsDevice)
            }
            val player = mc.player ?: return@on
            if (!holdingBow(player) || !onDevice(player) || deviceDone) return@on
            val now = System.currentTimeMillis()
            if (now - lastShot < bowCooldownMs()) return@on
            val aim = pendingAim ?: return@on
            val shotAt = pendingShotAt
            if (shotAt == null || now - shotAt >= RESHOOT_MS) {
                pendingShotAt = now
                shoot(player, aim, 1)
            }
        }
        on<WorldChangeEvent> { reset() }
    }

    override fun onDisable() {
        reset()
        super.onDisable()
    }

    private fun reset() {
        scores.clear()
        emeraldSpawned.clear()
        pendingAim = null
        pendingShotAt = null
        deviceDone = false
        if (rotated) SilentAim.release(this)
        rotated = false
    }

    private fun onDevice(player: LocalPlayer): Boolean {
        if (player.y != 127.0) return false
        val dx = 63.5 - player.x
        val dz = 35.5 - player.z
        if (sqrt(dx * dx + dz * dz) >= 0.5) return false
        return !dungeonsOnly || (DungeonUtils.inBoss && DungeonUtils.isFloor(7))
    }

    private fun holdingBow(player: LocalPlayer): Boolean {
        if (!SilentSwap.free()) return false
        val held = player.mainHandItem
        return !held.isEmpty && bow.lowercase() in held.hoverName.string.lowercase()
    }

    private fun adjacentAimPoints(x: Int, y: Int) = AIM_POINTS.filter { it.y == y && (it.left == x || it.right == x) }

    private fun score(x: Int, y: Int) = scores[Cell(x, y)] ?: 2

    /** Turns the server-side aim between the two targets and fires along it in the same packet. */
    private fun shoot(player: LocalPlayer, aim: AimPoint, holdTicks: Int) {
        val target = Vec3(aim.aimX + 0.5 + (Math.random() - 0.5) * 0.04, aim.y + 0.9 + (Math.random() - 0.5) * 0.002, WALL_Z.toDouble())
        val feet = player.position()
        var yaw = Math.toDegrees(atan2(target.z - feet.z, target.x - feet.x)) - 90.0
        if (yaw < -180.0) yaw += 360.0
        if (yaw > 180.0) yaw -= 360.0
        val eye = player.eyePosition
        val v = target.subtract(eye)
        val pitch = -Math.toDegrees(atan2(v.y, sqrt(v.x * v.x + v.z * v.z))).toFloat()
        if (!SilentAim.set(RotationUtils.continuous(player, yaw.toFloat()), pitch, this)) return
        rotated = true
        releaseInTicks = holdTicks
        lastShot = System.currentTimeMillis()
        use(player, SilentAim.sentYaw(player), pitch)
    }

    private fun use(player: LocalPlayer, yaw: Float, pitch: Float) {
        val gameMode = mc.gameMode ?: return
        val level = mc.level ?: return
        if (gameMode.playerMode == GameType.SPECTATOR) return
        gameMode.ensureHasSentCarriedItem()
        gameMode.startPrediction(level) { sequence ->
            val held = player.getItemInHand(InteractionHand.MAIN_HAND)
            if (!player.cooldowns.isOnCooldown(held)) held.use(level, player, InteractionHand.MAIN_HAND)
            ServerboundUseItemPacket(InteractionHand.MAIN_HAND, sequence, yaw, pitch)
        }
    }

    /** A shortbow's cooldown is 10 ticks scaled down by the attack speed the tab list shows. */
    private fun bowCooldownMs(): Double {
        val speed = mc.connection?.listedOnlinePlayers?.firstNotNullOfOrNull { info ->
            info.tabListDisplayName?.string?.noControlCodes?.let { ATTACK_SPEED.find(it)?.groupValues?.get(1)?.toIntOrNull() }
        } ?: return 10.0
        return 10.0 / (1.0 + speed / 100.0) * 50.0
    }
}
