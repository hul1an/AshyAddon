package com.ashyaddon.features.rift

import com.ashyaddon.Categories
import com.ashyaddon.events.TickStartEvent
import com.ashyaddon.events.WorldChangeEvent
import com.ashyaddon.utils.EasedAim
import com.ashyaddon.utils.MoveFix
import com.ashyaddon.utils.RotationUtils
import com.ashyaddon.utils.SilentAim
import com.odtheking.odin.clickgui.settings.impl.NumberSetting
import com.odtheking.odin.events.BlockUpdateEvent
import com.odtheking.odin.events.PacketEvent
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Module
import com.odtheking.odin.utils.skyblock.Island
import com.odtheking.odin.utils.skyblock.LocationUtils
import net.minecraft.core.BlockPos
import net.minecraft.client.player.LocalPlayer
import net.minecraft.network.protocol.game.ServerboundAttackPacket
import net.minecraft.world.entity.Entity
import net.minecraft.world.level.ClipContext
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import kotlin.math.abs
import kotlin.math.hypot

/**
 * The Scribe you hit turns the ground near it into coal blocks; looking at one turns it gold.
 * Picks coal near your Scribe, preferring blocks ahead of where you walk, and eases the server-side aim onto each.
 */
object AutoScribe : Module(
    name = "(A) Auto Scribe",
    category = Categories.RIFT,
    description = "Turns your server-side view to each coal block a Scribe makes so they become gold. Your camera does not move."
) {
    private val speed by NumberSetting("Rotation Speed", 80.0, 5.0..100.0, 5.0, desc = "How quickly your view turns from one coal block to the next.", unit = "%")

    // a Scribe stays ours this many ticks after our last hit
    private const val OURS_TICKS = 2400L
    private const val CLAIM_RANGE = 10.0
    private const val RIVAL_RANGE = 24.0
    private const val FAR_RANGE = 20.0
    private const val RANGE = 10.0
    // ticks looking at a block before we count it done, and how long to wait for it to turn
    private const val PREDICT_DWELL_TICKS = 2
    private const val PREDICT_TIMEOUT_TICKS = 30L
    private const val PREDICT_TRIES = 3
    private const val MOVING_CONE = 45f
    private const val MIN_MOVING_DISTANCE = 2.0

    private val predicted = HashMap<Long, Long>()
    private val tries = HashMap<Long, Int>()
    private val aim = EasedAim(this)
    private val coal = HashSet<Long>()
    private val setAside = HashSet<Long>()
    private var target: BlockPos? = null
    private var aimPoint: Vec3 = Vec3.ZERO
    private var lookedTicks = 0
    private var ours: Entity? = null
    private var oursName: Entity? = null
    private var oursAt: Vec3? = null
    private var oursHitAt = Long.MIN_VALUE / 2
    private var roundOn = false

    init {
        on<BlockUpdateEvent> {
            val packed = pos.asLong()
            if (!updated.`is`(Blocks.COAL_BLOCK)) {
                coal.remove(packed)
                setAside.remove(packed)
                predicted.remove(packed)
                tries.remove(packed)
            } else if (!old.`is`(Blocks.COAL_BLOCK) && LocationUtils.isCurrentArea(Island.Rift) && ourCoal(pos)) {
                roundOn = true
                coal.add(packed)
            }
        }

        on<PacketEvent.Send> {
            val attack = packet as? ServerboundAttackPacket ?: return@on
            val level = mc.level ?: return@on
            if (!LocationUtils.isCurrentArea(Island.Rift)) return@on
            val hit = level.getEntity(attack.entityId()) ?: return@on
            val name = if (isScribeName(hit)) hit else {
                val body = hit.boundingBox
                val over = AABB(body.minX - 0.6, body.minY, body.minZ - 0.6, body.maxX + 0.6, body.maxY + 3.0, body.maxZ + 0.6)
                level.getEntities(hit, over) { isScribeName(it) }.firstOrNull()
            } ?: return@on
            ours = hit
            oursName = name
            oursAt = hit.position()
            oursHitAt = level.gameTime
        }

        on<TickStartEvent> {
            val self = mc.player
            val level = mc.level
            if (self == null || level == null || !LocationUtils.isCurrentArea(Island.Rift)) return@on standDown()
            ours?.takeIf { !it.isRemoved }?.let { oursAt = it.position() }
            if (roundOn && !hasWork()) {
                roundOn = false
                coal.clear()
                setAside.clear()
            }
            if (coal.isEmpty()) return@on standDown()
            coal.removeIf { !level.getBlockState(BlockPos.of(it)).`is`(Blocks.COAL_BLOCK) }

            val eye = SilentAim.sentEye(self)
            val motion = if (self.onGround()) self.deltaMovement.multiply(1.0, 0.0, 1.0) else self.deltaMovement
            val next = eye.add(motion)
            val wireYaw = self.yRotLast
            val wirePitch = self.xRotLast
            val walking = walkingYaw(self)
            val now = level.gameTime
            predicted.entries.removeIf { (packed, at) ->
                if (now - at <= PREDICT_TIMEOUT_TICKS) return@removeIf false
                val looks = (tries[packed] ?: 0) + 1
                tries[packed] = looks
                if (looks >= PREDICT_TRIES) setAside.add(packed)
                true
            }
            val current = target
            val fallback = current != null && !walking.isNaN() && !preferred(next, current, walking)
            if (fallback || current == null || current.asLong() !in coal || current.asLong() in setAside || current.asLong() in predicted) {
                pick(self, next, wireYaw, wirePitch, walking)
            }
            var aimed = target ?: return@on standDown()

            val end = eye.add(RotationUtils.dir(wireYaw, wirePitch).scale(RANGE))
            val hit = level.clip(ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, self))
            if (hit.type == HitResult.Type.BLOCK && hit.blockPos == aimed && ++lookedTicks >= PREDICT_DWELL_TICKS) {
                predicted[aimed.asLong()] = now
                pick(self, next, wireYaw, wirePitch, walking)
                aimed = target ?: return@on standDown()
            }
            val share = (speed / 100.0).toFloat()
            // aim from where we'll be by the time the turn lands
            val lead = eye.add(motion.scale(1.0 / share))
            if (!aim.step(lead, aimPoint, wireYaw, wirePitch, share)) return@on standDown()
            SilentAim.straightenWalk(this@AutoScribe)
        }

        on<WorldChangeEvent> {
            coal.clear()
            roundOn = false
            ours = null
            oursName = null
            oursAt = null
            oursHitAt = Long.MIN_VALUE / 2
            standDown()
        }
    }

    override fun onDisable() {
        coal.clear()
        roundOn = false
        standDown()
        super.onDisable()
    }

    private fun ourCoal(pos: BlockPos): Boolean {
        val level = mc.level ?: return false
        val at = oursAt ?: return false
        if (level.gameTime - oursHitAt > OURS_TICKS && coal.isEmpty()) return false
        val centre = Vec3.atCenterOf(pos)
        val mine = horizontal(centre, at)
        if (mine > CLAIM_RANGE) return false
        // coal closer to someone else's Scribe is theirs
        return level.getEntities(null as Entity?, AABB(pos).inflate(RIVAL_RANGE)) { isScribeName(it) }.none {
            it !== ours && it !== oursName && horizontal(it.position(), at) >= 1.5 && horizontal(centre, it.position()) < mine
        }
    }

    private fun horizontal(a: Vec3, b: Vec3) = hypot(a.x - b.x, a.z - b.z)

    private fun isScribeName(entity: Entity) = "Scribe" in entity.name.string

    private fun walkingYaw(self: LocalPlayer): Float {
        val forward = MoveFix.impulse(mc.options.keyUp.isDown, mc.options.keyDown.isDown)
        val strafe = MoveFix.impulse(mc.options.keyLeft.isDown, mc.options.keyRight.isDown)
        return if (forward == 0f && strafe == 0f) Float.NaN else Math.toDegrees(MoveFix.direction(self.yRot, forward.toDouble(), strafe.toDouble())).toFloat()
    }

    private fun preferred(eye: Vec3, pos: BlockPos, walking: Float): Boolean {
        val look = RotationUtils.look(eye, topFace(pos, 0.0, 0.0))
        return abs(RotationUtils.wrapDegrees(look[0] - walking)) <= MOVING_CONE &&
            hypot(pos.x + 0.5 - eye.x, pos.z + 0.5 - eye.z) >= MIN_MOVING_DISTANCE
    }

    private fun pick(self: LocalPlayer, eye: Vec3, yaw: Float, pitch: Float, walking: Float) {
        val level = mc.level ?: return
        val previous = target
        target = null
        val moving = !walking.isNaN()
        var bestTier = Int.MAX_VALUE
        var best = Float.MAX_VALUE
        for (packed in coal) {
            if (packed in setAside || packed in predicted) continue
            val pos = BlockPos.of(packed)
            val point = topFace(pos, 0.0, 0.0)
            val distance = eye.distanceTo(point)
            if (distance > FAR_RANGE) continue
            // 0: in reach and ahead, 1: in reach, 2: walk to it
            val tier = if (distance > RANGE) 2 else if (moving && !preferred(eye, pos, walking)) 1 else 0
            if (tier > bestTier) continue
            val hit = level.clip(ClipContext(eye, point, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, self))
            if (hit.type == HitResult.Type.BLOCK && hit.blockPos != pos) continue
            val look = RotationUtils.look(eye, point)
            val score = if ((tier != 0 || !moving) && tier != 2) RotationUtils.angleBetween(yaw, pitch, look[0], look[1]) else distance.toFloat()
            if (tier < bestTier || score < best) {
                bestTier = tier
                best = score
                target = pos
            }
        }
        val picked = target
        if (picked != null && picked != previous) {
            lookedTicks = 0
            aimPoint = topFace(picked, (Math.random() - 0.5) * 0.5, (Math.random() - 0.5) * 0.5)
        }
    }

    private fun topFace(pos: BlockPos, dx: Double, dz: Double) = Vec3(pos.x + 0.5 + dx, pos.y + 1.0, pos.z + 0.5 + dz)

    private fun hasWork() = coal.any { it !in setAside }

    private fun standDown() {
        aim.release()
        target = null
        lookedTicks = 0
        if (coal.isEmpty()) {
            setAside.clear()
            predicted.clear()
            tries.clear()
        }
    }
}
