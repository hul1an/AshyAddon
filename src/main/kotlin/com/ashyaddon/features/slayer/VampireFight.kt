package com.ashyaddon.features.slayer

import com.ashyaddon.utils.RotationUtils
import com.ashyaddon.utils.SlayerBoss
import com.ashyaddon.utils.SmoothAim
import com.ashyaddon.utils.humanGap
import com.ashyaddon.utils.path.Ground
import com.ashyaddon.utils.path.PathWalker
import com.odtheking.odin.OdinMod.mc
import net.minecraft.client.KeyMapping
import net.minecraft.client.player.ClientInput
import net.minecraft.client.player.LocalPlayer
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.decoration.ArmorStand
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.EntityHitResult
import net.minecraft.world.phys.Vec3
import kotlin.math.abs
import kotlin.random.Random

/** Walks, aims and clicks through a Bloodfiend, letting go for Mania and Impel if something else does those. */
internal class VampireFight(
    private val timers: BossTimers,
    private val cps: () -> Double,
    private val aimSpeed: () -> Double,
    phaseSkip: () -> Double,
    private val autoMania: () -> Boolean,
    private val autoImpel: () -> Boolean,
    private val handsFull: () -> Boolean
) {
    private val aim = SmoothAim { 6 / aimSpeed() }
    private val walker = PathWalker()
    private var held: Entity? = null
    private var otherTicks = 0
    private var nextClick = 0L
    private var nextUse = 0L
    private var lastHit = 0L

    /** When [hunt] last had a vampire to go for. */
    var lastPrey = 0L
        private set
    private var otherAim = false

    private val watch = BossWatch(phaseSkip)
    private val chasers = Chasers()
    private val plan = ManiaPlan(timers)
    private val impel = Impel(aim, handsFull)
    private var escape: Vec3? = null

    private val unreachable = HashSet<Int>()
    private var triedSince = 0L

    fun reset() {
        letGo()
        walker.reset()
        held = null
        watch.reset()
        plan.reset()
        chasers.reset()
        escape = null
        unreachable.clear()
    }

    fun letGo() {
        walker.stop()
        aim.stop()
        impel.drop()
    }

    fun frame(self: LocalPlayer, partialTick: Float) = aim.frame(self, partialTick)

    fun tick(self: LocalPlayer, sighting: SlayerBoss.Sighting?) {
        watch.tick(self, sighting)
        chasers.tick(self, sighting?.body())
        val landing = watch.landing
        if (otherAim || watch.mania && !autoMania() || impelled() && !autoImpel()) return letGo()
        if (autoImpel()) {
            val now = System.currentTimeMillis()
            val far = landing?.let { flat(it, self.position()) } ?: 0.0
            impel.tick(self, plan.spare) { from, to -> timers.noClaws(now, from, to, far) }
        }
        if (landing == null) {
            walker.stop()
            return aim.stop()
        }
        if (watch.mania) return mania(self, landing)
        plan.reset()
        val chaser = chasers.nearest
        // knockback costs more than anything else going on, and it only takes one hit to land
        val ichor = watch.ichors.firstOrNull()
        if (chaser == null && watch.springs.isNotEmpty() && (ichor == null || watch.left(ichor) > ICHOR_FIRST)) return engage(self, watch.springs, true)
        val living = watch.clotgoyles
        val body = sighting?.body()
        val place = standAt(self) ?: if (ichor != null && !watch.slamming) behind(self, ichor, landing) else null
        if (place != null) walker.walk(self, place, 0.4, true) else if (watch.slamming) walker.stop()
        when {
            chaser != null -> engage(self, listOf(chaser), false, walk = place == null && !watch.slamming)
            living.isNotEmpty() -> engage(self, living, false, walk = place == null)
            watch.standing && body != null -> engage(self, listOf(body), false, walk = place == null)
            else -> await(self, landing, walk = place == null && !watch.slamming)
        }
    }

    /** He can't be hurt, so it's all about where we are; whatever else comes near still gets hit. */
    private fun mania(self: LocalPlayer, boss: Vec3) {
        val ichor = watch.ichors.firstOrNull()
        plan.tick(self, boss, ichor?.position(), ichor?.let { ICHOR_WORTH + (25 - watch.left(it)) } ?: 0.0, watch.springs.map { it.position() })
        val spot = plan.spot
        // stops early by as far as it slides
        val slide = if (self.onGround()) self.deltaMovement.scale(SLIDE) else Vec3.ZERO
        if (spot == null || flat(self.position().add(slide.x, 0.0, slide.z), spot) < 0.25) walker.stop() else walker.walk(self, spot, 0.15)

        val run = plan.heading
        val near = chasers.nearest ?: (watch.springs + watch.clotgoyles).firstOrNull { self.eyePosition.distanceTo(RotationUtils.closestPoint(it.boundingBox, self.eyePosition)) <= SWING_RANGE }
        when {
            run != null -> aim.along(run)
            near != null -> engage(self, listOf(near), near in watch.springs, walk = false)
            spot != null && flat(self.position(), spot) > 2.5 -> walker.yaw?.let { aim.along(it) }
            else -> aim.at(boss)
        }
    }

    /** With the ichor between him and us, so the claws he throws at us go through it. */
    private fun behind(self: LocalPlayer, ichor: Entity, boss: Vec3): Vec3? {
        val ground = Ground(self.level())
        // its head is what shows, the rest is in the floor
        val at = ground.below(ichor.eyePosition)
        val line = (if (flat(at, boss) > 1.0) at.subtract(boss) else self.position().subtract(boss)).multiply(1.0, 0.0, 1.0).normalize()
        return listOf(0.5, 0.0).map { at.add(line.scale(it)) }.firstOrNull { !ground.stand(it.x, it.z, it.y - 1, it.y + Ground.STEP).isNaN() }
    }

    /** Where to be while he's up for Stonewrath, or null to go by the target. He aims at us, so it's on the skulls until he locks on, then out. */
    private fun standAt(self: LocalPlayer): Vec3? {
        if (!watch.slamming) {
            escape = null
            return null
        }
        if (watch.locked) return escape ?: clearestWay(self).also { escape = it }
        return if (watch.skulls.isNotEmpty()) pile(self, watch.skulls) else null
    }

    /** Aims at where he's about to come down and is already swinging when he does. */
    private fun await(self: LocalPlayer, landing: Vec3, walk: Boolean) {
        held = null
        if (walk) walker.walk(self, landing, STAND_OFF, true)
        // right on top of us there's nothing to turn to
        if (flat(landing, self.position()) < 1.0) aim.stop() else aim.at(landing)
        if (watch.slamming) return
        val hit = (mc.hitResult as? EntityHitResult)?.entity
        if (hit != null && hit !== watch.bat && !unclaimed(hit)) return
        val half = PLAYER_WIDTH / 2
        if (hit != null || nearCrosshair(self, AABB(landing.x - half, landing.y, landing.z - half, landing.x + half, landing.y + PLAYER_HEIGHT, landing.z + half))) swing(false)
    }

    /** A Bloodfiend that isn't someone else's: his name can come a moment after his body. */
    private fun unclaimed(entity: Entity) = SlayerBoss.bloodfiendBody(entity) && SlayerBoss.sightings().none { it.body() === entity && !it.mine() }

    fun hear(self: LocalPlayer, sound: String, from: Vec3) = watch.hear(self, sound, from)

    fun knocked(self: LocalPlayer, push: Vec3) = chasers.knocked(self, push, !watch.mania)

    fun attacked(id: Int) = chasers.attacked(id)

    /** Writes down how a slam that hit us looked. */
    fun slammed(self: LocalPlayer) = watch.record(self, "hit by Stonewrath")

    /** The server sets you back if you walk by the camera while something else sends it another rotation, so the fight waits for that to end. */
    fun sentMotion(self: LocalPlayer) {
        otherAim = abs(RotationUtils.wrapDegrees(self.yRotLast - self.yRot)) > 0.01f || abs(self.xRotLast - self.xRot) > 0.01f
    }

    fun steer(self: LocalPlayer, input: ClientInput) {
        walker.steer(self, input)
        impel.steer(input)
    }

    /** Goes to [spot] and kills the vampires around it as they come; true once we're there. */
    fun hunt(self: LocalPlayer, spot: Vec3): Boolean {
        val there = inArea(self, spot, AREA)
        if (otherAim) {
            letGo()
            return there
        }
        val around = AABB.ofSize(spot, AREA * 2, AREA_HEIGHT * 4, AREA * 2)
        val vampires = vampires(self, around, null).filter { inArea(it, spot, AREA) && it.id !in unreachable }
        if (there && vampires.isNotEmpty()) {
            val before = held
            val now = System.currentTimeMillis()
            lastPrey = now
            engage(self, vampires, false, patient = false)
            if (held !== before || lastHit >= now) triedSince = now
            else if (now - triedSince > GIVE_UP_MS) held?.let { unreachable.add(it.id) }
            return true
        }
        walker.walk(self, spot, 1.0)
        walker.yaw?.let { aim.along(it) } ?: aim.stop()
        return there
    }

    private fun engage(self: LocalPlayer, targets: List<Entity>, bothButtons: Boolean, walk: Boolean = true, patient: Boolean = true) {
        val target = pick(self, targets)
        // a spring's feet are under the floor
        if (walk) walker.walk(self, if (target is ArmorStand) target.eyePosition else target.position(), STAND_OFF, patient)
        aim.at(target)
        val now = System.currentTimeMillis()
        val hit = (mc.hitResult as? EntityHitResult)?.entity
        if (hit in targets) lastHit = now
        // a right click into the air could use the weapon's ability, so the spring has to be under the crosshair
        else if (bothButtons || hit != null || !self.hasLineOfSight(target) || !nearCrosshair(self, target.boundingBox)) return
        swing(bothButtons)
    }

    private fun swing(bothButtons: Boolean) {
        val now = System.currentTimeMillis()
        if (handsFull() || impel.looking) return
        if (bothButtons) {
            // two fingers never start together
            if (now - nextUse > PAUSED_MS) nextUse = now + Random.nextLong(20, 80)
            if (now >= nextUse) {
                KeyMapping.click(mc.options.keyUse.key)
                nextUse = after(nextUse, now, mashGap())
            }
        }
        if (now < nextClick) return
        KeyMapping.click(mc.options.keyAttack.key)
        nextClick = after(nextClick, now, if (bothButtons) mashGap() else humanGap(cps()))
    }

    /** Counts from when the last click was due, or the ticks in between would slow it down. */
    private fun after(due: Long, now: Long, gap: Long) = (if (now - due > PAUSED_MS) now else due) + gap

    /** As fast as a player mashes a button, and never over 12 a second. */
    private fun mashGap() = humanGap(MASH_CPS).coerceAtLeast(84)

    private fun nearCrosshair(self: LocalPlayer, target: AABB): Boolean {
        val eye = self.eyePosition
        val closest = RotationUtils.closestPoint(target, eye)
        if (eye.distanceTo(closest) > SWING_RANGE) return false
        val look = RotationUtils.look(eye, Vec3(target.center.x, closest.y, target.center.z))
        return RotationUtils.angleBetween(look[0], look[1], self.yRot, self.xRot) <= SWING_FOV
    }

    /** Stays on one target while it lasts, so the aim isn't pulled between two. */
    private fun pick(self: LocalPlayer, targets: List<Entity>): Entity {
        val old = held?.takeIf { it.isAlive }
        if (old != null && old in targets) {
            otherTicks = 0
            return old
        }
        if (old != null && otherTicks++ < SWITCH_TICKS) return old
        otherTicks = 0
        return targets.minBy { it.boundingBox.distanceToSqr(self.eyePosition) }.also { held = it }
    }

    /** The middle of the biggest group of skulls one slam could cover, out of those we can get to in time. */
    private fun pile(self: LocalPlayer, skulls: List<Vec3>): Vec3 {
        val near = skulls.filter { flat(it, self.position()) <= SLAM_WALK }.ifEmpty { skulls }
        val group = near.map { one -> near.filter { flat(it, one) <= PILE_RADIUS } }.maxBy { it.size }
        return Vec3(group.sumOf { it.x } / group.size, group[0].y, group.sumOf { it.z } / group.size)
    }

    /** The end of the longest straight walk out of the slam, so getting clear never turns into a trip around a wall. */
    private fun clearestWay(self: LocalPlayer): Vec3? {
        val ground = Ground(self.level())
        val from = self.position()
        for (far in ESCAPE downTo 2) for (i in 0 until 16) {
            val to = from.add(RotationUtils.dir(i * 22.5f, 0f).scale(far.toDouble()))
            if (ground.straight(from, to)) return to
        }
        return null
    }

    private companion object {
        // seconds an ichor has left when it goes before a spring, and the hearts breaking one is worth to begin with
        const val ICHOR_FIRST = 12.0
        const val ICHOR_WORTH = 8.0
        const val SLIDE = 2.2
        const val PLAYER_WIDTH = 0.6
        const val PLAYER_HEIGHT = 1.8
        const val SLAM_WALK = 10.0
        const val PILE_RADIUS = 4.0
        const val ESCAPE = 7
        const val STAND_OFF = 1.5
        const val SWITCH_TICKS = 3
        const val MASH_CPS = 11.5
        const val PAUSED_MS = 100L
        // a little past reach, and degrees off the middle of the target
        const val SWING_RANGE = 4.0
        const val SWING_FOV = 25f
        const val AREA = 20.0
        const val AREA_HEIGHT = 3.0
        const val GIVE_UP_MS = 10_000L
    }
}
