package com.ashyaddon.features.slayer

import com.ashyaddon.utils.RotationUtils
import com.ashyaddon.utils.path.Ground
import net.minecraft.client.player.LocalPlayer
import net.minecraft.core.BlockPos
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.phys.Vec3
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin

/**
 * Where to be during Mania: on the next safe ring in time, where a Twinclaws knock still ends on it, lined up so the claws break a Blood Ichor,
 * and running sideways out of their way on the rings that are far enough out.
 */
internal class ManiaPlan(private val timers: BossTimers) {
    private class Place(val at: Vec3, val r: Double, val gaps: Int = 0)

    var spot: Vec3? = null
        private set
    /** Which way we're about to run, so the camera is already there and it can be a sprint. */
    var heading: Float? = null
        private set
    private var ring = -1
    private var shownAt = 0L
    private var planIn = 0
    private var wasKnown = false
    private var side = 0
    private var sideR = 0.0
    private var stoppedAt = 0L

    /** Milliseconds we could lose on the way and still be on the ring in time. */
    var spare = Long.MAX_VALUE
        private set

    fun reset() {
        spot = null
        heading = null
        ring = -1
        shownAt = 0
        planIn = 0
        wasKnown = false
        side = 0
        spare = Long.MAX_VALUE
        timers.clawChance = 1.0
        timers.pulseSeen(0, true)
    }

    fun tick(self: LocalPlayer, boss: Vec3, ichor: Vec3?, ichorWorth: Double, springs: List<Vec3>) {
        val now = System.currentTimeMillis()
        val ground = Ground(self.level())
        val from = self.position()
        val speed = timers.walkSpeed(self)
        val run = if (self.isSprinting) speed else speed * SPRINT
        readRing(self, boss, now)
        // the server looks at the block under us a ping before we see the pulse, and keeps looking until the next ring is up
        val looks = shownAt + SHOWN_MS - ping
        val known = ring >= 0 && now < shownAt + SHOWN_MS + COAL_MS + AFTER_MS
        spare = if (known && now < looks) looks - now - (spot?.let { flat(from, it) } ?: 0.0).let { (it / speed * 1000).toLong() } - START_MS else Long.MAX_VALUE
        timers.pulseSeen(if (ring < 0) 0 else shownAt + SHOWN_MS, known && now < shownAt + SHOWN_MS)

        if (sidestep(self.level(), ground, boss, from, now, known, looks, ichor != null, run)) return
        if (known == wasKnown && --planIn > 0 && spot != null) return
        planIn = PLAN_EVERY
        wasKnown = known

        val old = spot
        val aim = timers.clawAim(now)
        val clawsSoon = aim > 0 && aim - now < CLAWS_SOON_MS
        fun chance(place: Place): Double {
            val aside = run * (timers.clawCheck(now, place.r) - aim - if (ichor != null) LATE_START_MS else 0L) / 1000
            return if (aside < WORTH_IT || (1 downTo -1 step 2).none { runs(self.level(), ground, boss, place, it, known) }) 1.0 else hitChance(aside)
        }

        val onRing = known && green(self.level(), from.x, from.y, from.z)
        fun cost(place: Place): Double {
            val far = flat(from, place.at)
            val reach = (far / speed * 1000).toLong() + START_MS
            var cost = far * 0.05
            if (known) {
                cost += timers.pulseHearts * timers.late(reach.toDouble(), looks - now)
                cost += 0.4 * abs(place.r - (FROM[ring] + TO[ring]) / 2) + 0.2 * place.gaps
                // not over the coal to get to the other side of the ring
                if (onRing && now + reach > looks && !greenWay(self.level(), from, place.at)) cost += timers.pulseHearts
            } else cost += 0.05 * abs(place.r - MIDDLE) + place.gaps
            if (old != null && flat(old, place.at) < 1.0) cost -= 0.6
            for (spring in springs) cost += max(0.0, flat(spring, place.at) - SPRING_REACH)
            // if they got us, we only hear it a ping later, wherever we've walked to by then
            val knock = timers.clawCheck(now, place.r) + ping
            if (!clawsSoon || now > knock) return cost
            val thrown = now > knock - ping

            if (ichor != null && !thrown) {
                // either claw will do, they leave him opposite ways; the one behind is later and less sure
                val x = (place.at.x - boss.x) / place.r
                val z = (place.at.z - boss.z) / place.r
                val ix = ichor.x - boss.x
                val iz = ichor.z - boss.z
                val miss = ((abs(ix * z - iz * x) - 0.3) / 1.2).coerceIn(0.0, 1.0)
                cost += ichorWorth * max(miss, if (reach > aim - now) 0.6 else if (ix * x + iz * z < 0) 0.1 else 0.0)
            }
            val hit = if (thrown) timers.clawChance else chance(place)
            if (!thrown) cost += timers.clawHearts * hit * 0.4
            if (hit > 0.2) {
                val away = place.at.subtract(boss).multiply(1.0, 0.0, 1.0).normalize().scale(BossTimers.KNOCK_BLOCKS)
                val x = place.at.x + away.x
                val z = place.at.z + away.z
                // with a wall right behind us there's no knock
                if (!ground.clear(place.at.x, place.at.z, x, z, place.at.y + Ground.STEP, place.at.y + Ground.HEIGHT)) return cost
                val feet = ground.stand(x, z, place.at.y - 1.1, place.at.y + Ground.STEP)
                if (feet.isNaN()) cost += 3 * hit
                else if (known && knock < looks + COAL_MS && (place.r + BossTimers.KNOCK_BLOCKS > TO[ring] - EDGE || !green(self.level(), x, feet, z))) {
                    val back = BossTimers.KNOCK_AIR_MS + START_MS + max(0.0, place.r + BossTimers.KNOCK_BLOCKS - TO[ring] + EDGE) / speed * 1000
                    cost += timers.pulseHearts * hit * timers.late(back, looks - knock)
                }
            }
            return cost
        }

        val ranked = places(self, ground, boss, ichor, known).map { it to cost(it) }.sortedBy { it.second }
        val best = (ranked.take(TRY).firstOrNull { ground.straight(from, it.first.at) } ?: ranked.firstOrNull())?.first
        spot = best?.at
        // sidestepping hasn't been tried enough to go without the ice
        if (best == null || !clawsSoon) timers.clawChance = 1.0
        else if (now < timers.clawCheck(now, best.r)) timers.clawChance = max(UNPROVEN, chance(best))
    }

    /** Runs round him from just before he takes aim until the claws are past. With an ichor in line it waits for him to have aimed first. */
    private fun sidestep(level: Level, ground: Ground, boss: Vec3, from: Vec3, now: Long, known: Boolean, looks: Long, waits: Boolean, speed: Double): Boolean {
        val aim = timers.clawAim(now)
        val r = flat(from, boss)
        val start = aim + if (waits) AIMED_MS else -RUN_UP_MS
        val until = timers.clawCheck(now, r) + AFTER_MS
        val aside = speed * (until - AFTER_MS - aim - if (waits) LATE_START_MS else 0L) / 1000
        // the ring can wait if there's time to get to it afterwards
        val toRing = if (known) max(0.0, max(FROM[ring] + EDGE - r, r - TO[ring] + EDGE)) / speed * 1000 else 0.0
        val stay = known && looks < until + toRing + LATER_MS
        // too close in there's no time for it
        if (aim == 0L || now < start - TURN_MS || now > until || now - stoppedAt < STOP_MS || side == 0 && aside < WORTH_IT || stay && !green(level, from.x, from.y, from.z)) {
            if (side != 0) stoppedAt = now
            side = 0
            heading = null
            return false
        }
        if (side == 0) sideR = if (stay) r.coerceIn(FROM[ring] + EDGE, TO[ring] - EDGE) else r
        val place = Place(from, sideR)
        if (side == 0) side = (1 downTo -1 step 2).filter { runs(level, ground, boss, place, it, stay) }.maxByOrNull { openness(level, ground, boss, place, it, stay) } ?: return false
        // the run is longer than what was checked, so it ends before a hole or the coal
        else if (now >= start && openness(level, ground, boss, place, side, stay) < BRAKE) {
            stoppedAt = now
            side = 0
            heading = null
            return false
        }
        val next = along(boss, place, side * AHEAD)
        heading = RotationUtils.look(from, next)[0]
        if (now < start) return false
        spot = next
        planIn = 0
        return true
    }

    /** Room to run that way round him without a wall or a drop, and with [stay] without leaving the ring. */
    private fun runs(level: Level, ground: Ground, boss: Vec3, place: Place, side: Int, stay: Boolean) = openness(level, ground, boss, place, side, stay) >= RUN

    private fun openness(level: Level, ground: Ground, boss: Vec3, place: Place, side: Int, stay: Boolean): Int {
        var y = place.at.y
        for (step in 1..(RUN + 3) * 2) {
            val at = along(boss, place, side * step / 2.0)
            val feet = ground.stand(at.x, at.z, y - Ground.STEP, y + Ground.STEP)
            if (feet.isNaN() || stay && !green(level, at.x, feet, at.z)) return (step - 1) / 2
            y = feet
        }
        return RUN + 3
    }

    /** [blocks] further round the same circle. */
    private fun along(boss: Vec3, place: Place, blocks: Double): Vec3 {
        val angle = atan2(place.at.z - boss.z, place.at.x - boss.x) + blocks / place.r
        return Vec3(boss.x + cos(angle) * place.r, place.at.y, boss.z + sin(angle) * place.r)
    }

    private fun places(self: LocalPlayer, ground: Ground, boss: Vec3, ichor: Vec3?, known: Boolean): List<Place> {
        // the line through an ichor has to be exact, on its side of him or the other
        val lines = ichor?.let { atan2(it.z - boss.z, it.x - boss.x) }?.let { listOf(it, it + Math.PI) }.orEmpty()
        val radii = if (known) generateSequence(FROM[ring] + EDGE) { it + 0.5 }.takeWhile { it <= TO[ring] - EDGE } else generateSequence(3.0) { it + 1.2 }.takeWhile { it < 11.5 }
        val found = ArrayList<Place>()
        for (angle in List(ANGLES) { it * Math.PI * 2 / ANGLES } + lines) {
            val gaps = gaps(self, ground, boss, angle)
            for (r in radii) {
                val x = boss.x + cos(angle) * r
                val z = boss.z + sin(angle) * r
                val feet = ground.stand(x, z, self.y - 2.5, self.y + 1.5)
                if (feet.isNaN()) continue
                // with room on every side, the server may have us a bit off
                if (known && !(green(self.level(), x - ROOM, feet, z) && green(self.level(), x + ROOM, feet, z) && green(self.level(), x, feet, z - ROOM) && green(self.level(), x, feet, z + ROOM))) continue
                found.add(Place(Vec3(x, feet, z), r, gaps))
            }
        }
        return found
    }

    /** Holes and walls on the way from the innermost ring to the outermost, since the next one could be any. */
    private fun gaps(self: LocalPlayer, ground: Ground, boss: Vec3, angle: Double): Int {
        var y = Double.NaN
        return generateSequence(3.0) { it + 0.5 }.takeWhile { it < 11.5 }.count { r ->
            val x = boss.x + cos(angle) * r
            val z = boss.z + sin(angle) * r
            y = if (y.isNaN()) ground.stand(x, z, self.y - 2.5, self.y + 1.5) else ground.stand(x, z, y - 1, y + Ground.STEP)
            y.isNaN()
        }
    }

    /** Which of the four rings is green. A new one is never the one before it, so a change is when it showed up. */
    private fun readRing(self: LocalPlayer, boss: Vec3, now: Long) {
        // nothing is his yet in the first second
        val left = timers.maniaEnds - now
        if (left > FIRST_RING_MS) return
        val greens = IntArray(4)
        val all = IntArray(4)
        val pos = BlockPos.MutableBlockPos()
        val floorY = floor(self.y - 0.1).toInt()
        for (x in floor(boss.x - 13).toInt()..floor(boss.x + 13).toInt()) for (z in floor(boss.z - 13).toInt()..floor(boss.z + 13).toInt()) {
            val band = RINGS.indexOfFirst { hypot(x + 0.5 - boss.x, z + 0.5 - boss.z) < it }
            if (band < 0) continue
            for (y in floorY + 2 downTo floorY - 3) {
                val block = self.level().getBlockState(pos.set(x, y, z)).block
                // the rest is coal after a pulse, and a ring's edge reaches into the ones next to it
                if (block != GREEN && block != RED && block != Blocks.REDSTONE_BLOCK && block != Blocks.COAL_BLOCK) continue
                all[band]++
                if (block == GREEN) greens[band]++
                break
            }
        }
        // someone else's Mania can reach into ours
        val best = (0..3).maxBy { if (greens[it] == 0) 0.0 else greens[it].toDouble() / all[it] }
        if (greens[best] * 2 < all[best] || greens[best] == 0 || best == ring || ring >= 0 && now - shownAt < CHANGE_MS) return
        // joining in the middle, the ring may be the one that's just been
        shownAt = if (ring >= 0 || left > FIRST_RING_MS - 600) now - 25 else (timers.nextPulse(now) - SHOWN_MS).let { if (it > now) it - BossTimers.PULSE_EVERY_MS else it }
        ring = best
    }

    private fun greenWay(level: Level, from: Vec3, to: Vec3): Boolean {
        val steps = (flat(from, to) * 2).toInt() + 1
        return (1..steps).all { green(level, from.x + (to.x - from.x) * it / steps, to.y, from.z + (to.z - from.z) * it / steps) }
    }

    private fun green(level: Level, x: Double, feet: Double, z: Double): Boolean {
        val pos = BlockPos.containing(x, feet - 0.2, z)
        return level.getBlockState(pos).block == GREEN
    }

    /** 1.6 blocks off their line still got us, 2.5 didn't. */
    private fun hitChance(aside: Double) = (1 - (aside - STILL_HITS) / 0.9).coerceIn(0.0, 1.0)

    private companion object {
        val GREEN: Block = Blocks.DYED_TERRACOTTA.green()
        val RED: Block = Blocks.DYED_TERRACOTTA.red()
        // how far out each ring goes, and where it's safe on it
        val RINGS = doubleArrayOf(4.75, 7.5, 10.1, 13.0)
        val FROM = doubleArrayOf(1.7, 4.7, 7.4, 9.9)
        val TO = doubleArrayOf(4.8, 7.6, 10.2, 12.8)
        const val MIDDLE = 7.5
        const val EDGE = 0.5
        const val ROOM = 0.35
        const val ANGLES = 40
        const val TRY = 60
        const val PLAN_EVERY = 3
        const val SPRING_REACH = 3.0

        // a ring is up this long before its pulse
        const val SHOWN_MS = 2270L
        const val CHANGE_MS = 2600L
        const val FIRST_RING_MS = 25_100L
        // and this long after it the coal still hurts, until the next ring is up
        const val COAL_MS = 1000L
        const val AFTER_MS = 200L
        const val START_MS = 120L

        const val CLAWS_SOON_MS = 4000L
        const val SPRINT = 1.3
        const val STILL_HITS = 1.6
        const val WORTH_IT = 2.1
        const val UNPROVEN = 0.35
        // full speed by the time he aims
        const val RUN_UP_MS = 250L
        const val TURN_MS = 350L
        const val AIMED_MS = 100L
        const val LATE_START_MS = 250L
        const val LATER_MS = 300L
        // blocks
        const val RUN = 5
        const val AHEAD = 3.5
        const val BRAKE = 2
        // the rest of the same claws
        const val STOP_MS = 2000L
    }
}
