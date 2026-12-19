package com.ashyaddon.features.slayer

import com.ashyaddon.utils.SlayerBoss
import com.odtheking.odin.OdinMod.mc
import com.odtheking.odin.utils.ServerUtils
import com.odtheking.odin.utils.noControlCodes
import net.minecraft.client.player.LocalPlayer
import net.minecraft.core.BlockPos
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.ai.attributes.Attributes
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max

/** What our Bloodfiend is about to hit us with, from the countdowns over his head. */
internal class BossTimers {
    private class Countdown(name: String) {
        private val pattern = Regex("$name ([\\d.]+)s")
        private var left: String? = null
        val running get() = left != null
        /** When it runs out or last did, 0 before the first one. */
        var endsAt = 0L
            private set

        fun read(texts: List<String>, now: Long) {
            val shown = texts.firstNotNullOfOrNull { pattern.find(it) }?.groupValues?.get(1)
            // the same number stays up for a tick or two
            if (shown != null && shown != left) endsAt = now + (shown.toDouble() * 1000).toLong()
            left = shown
        }
    }

    private var claws = Countdown("TWINCLAWS")
    private var mania = Countdown("MANIA")
    private var stonewrath = Countdown("STONEWRATH")
    private var tag: Entity? = null
    private var tagSeen = 0L
    private var nextLook = 0L
    private var tier = 4
    private var orderAt = 0L
    private var outsideSince = 0L
    // how much later a hit shows up than it should, learned from the damage lines
    private var clawsLate = 0L
    private var pulseLate = 300L

    /** Chance of the next claws catching us, less than 1 when we'll be out of their way. */
    var clawChance = 1.0
    // when a pulse lands by the rings themselves, and whether its ring is up already
    private var pulseAt = 0L
    private var ringUp = true

    val maniaEnds get() = mania.endsAt
    val clawHearts get() = CLAWS[tier]
    val pulseHearts get() = PULSE[tier]
    /** What he takes passively until the next chance to heal. */
    val drain get() = if (!fighting) 0.0 else if (tier == 5) 3.0 else 1.5

    fun pulseSeen(at: Long, known: Boolean) {
        pulseAt = at
        ringUp = known
    }

    fun nextPulse(now: Long) = pulses().firstOrNull { it > now } ?: now

    fun walkSpeed(self: LocalPlayer) = self.getAttributeValue(Attributes.MOVEMENT_SPEED) * BLOCKS_PER_SPEED

    /** When the countdown of the claws that are coming or still flying runs out, 0 if there haven't been any. */
    private fun clawsEnd(now: Long) = if (claws.endsAt == 0L || now < claws.endsAt + CLAWS_FLY_MS) claws.endsAt else claws.endsAt + CLAWS_EVERY_MS

    /** When he takes aim, going by where we are on our side: the line doesn't change after that. 0 for no claws. */
    fun clawAim(now: Long) = clawsEnd(now).let { if (it == 0L) 0 else it - AIM_MS - ping }

    /** When the server checks if they hit us, going by where we are on our side, [far] blocks from him. */
    fun clawCheck(now: Long, far: Double) = clawsEnd(now) + flight(far) - ping

    /** No claws to be caught by between two times. */
    fun noClaws(now: Long, from: Long, to: Long, far: Double) = clawAim(now).let { it == 0L || to < it - 150 || from > clawCheck(now, far) + ping + 250 }

    /** How long after the countdown they've flown [far] blocks. */
    private fun flight(far: Double) = (far / CLAWS_SPEED * 1000).toLong() - LAUNCH_MS

    private fun clawsLand(self: LocalPlayer) = claws.endsAt + flight(at?.let { flat(it, self.position()) } ?: 0.0) + clawsLate

    /** What's written over him and where, for the fight log. */
    var text = ""
        private set
    val at get() = tag?.position()

    /** He's up and it's ours. */
    val fighting get() = tag != null

    fun reset() {
        claws = Countdown("TWINCLAWS")
        mania = Countdown("MANIA")
        stonewrath = Countdown("STONEWRATH")
        tag = null
        text = ""
        orderAt = 0
        outsideSince = 0
    }

    fun tick(self: LocalPlayer, now: Long) {
        if (tag == null && now < nextLook) return
        nextLook = now + LOOK_MS
        val found = ourNameTag(self, tag)
        if (found == null) {
            if (tag != null && now - tagSeen > LOST_MS) reset()
            return
        }
        tag = found
        tagSeen = now
        val texts = found.level().getEntities(self, AABB.ofSize(found.position(), 2.0, 8.0, 2.0)).mapNotNull { SlayerBoss.nametagText(it) }
        text = texts.joinToString(" | ")
        for (one in listOf(claws, mania, stonewrath)) one.read(texts, now)
        SlayerBoss.sightings().firstOrNull { it.part() == SlayerBoss.Part.BLOODFIEND && it.owned() && it.tier() > 0 }?.let { tier = it.tier().coerceAtMost(5) }
        orderAt = if (!impelled()) 0 else if (orderAt == 0L) now else orderAt
        outsideSince = if (!mania.running || flat(found.position(), self.position()) <= CIRCLE) 0 else if (outsideSince == 0L) now else outsideSince
    }

    /** Everything that could land in the next few seconds. [ping] is how late the server hears about what we do, both ways. */
    fun hits(self: LocalPlayer, now: Long, ping: Long): List<Hit> {
        val boss = tag ?: return emptyList()
        val hits = ArrayList<Hit>()
        val clawHits = ArrayList<Long>()
        if (claws.endsAt > 0) {
            val last = clawsLand(self)
            if (last > now) {
                clawHits.add(last)
                hits.add(Hit("Twinclaws", last, CLAWS[tier], clawChance))
            }
            // the next one isn't up yet; it can come late but shows its countdown first
            val next = last + CLAWS_EVERY_MS
            if (!claws.running && now < next) {
                clawHits.add(max(next, now + CLAWS_SHOW_MS))
                hits.add(Hit("next Twinclaws", clawHits.last(), CLAWS[tier], 0.9))
            } else if (claws.running) hits.add(Hit("next Twinclaws", next, CLAWS[tier], 0.9))
        }
        val speed = walkSpeed(self)
        if (mania.running) {
            val pulses = pulses().filter { it > now }
            for ((i, at) in pulses.withIndex()) {
                val ring = if (i == 0 && ringUp) late(timeToRing(self, speed), at - now - ping) else NEXT_RING
                val claw = clawHits.firstOrNull { at - it in 0..KNOCK_MS }
                // the ring for a later pulse isn't there yet
                val knocked = if (claw == null) 0.0 else clawChance * if (i > 0 || !ringUp) KNOCKED_OFF else late(backToRing(self, boss.position(), speed), at - claw - ping)
                hits.add(Hit("Mania", at, PULSE[tier], maxOf(ring, knocked, 0.05)))
            }
            // the coal still hurts for a second, so a knock off the ring then counts too
            for (claw in clawHits) if (pulses().any { claw - it in 0..COAL_MS } && backToRing(self, boss.position(), speed) > 0) hits.add(Hit("the coal", claw + KNOCK_OFF_MS, PULSE[tier], clawChance))
        }
        if (stonewrath.endsAt > 0) {
            val at = stonewrath.endsAt + SLAM_MS
            val inside = SLAM_REACH - flat(boss.position(), self.position())
            if (at > now && inside > 0) hits.add(Hit("Stonewrath", at, SLAM, late(inside / speed * 1000, at - now - ping)))
        }
        if (orderAt > 0) {
            val at = orderAt + ORDER_MS
            // it's usually done well before this
            if (at > now) hits.add(Hit("Impel", at, ORDER[tier], if (at - now < ORDER_LATE_MS + ping) 0.8 else 0.02))
        }
        if (outsideSince > 0) {
            val first = outsideSince + ((now - outsideSince) / 1000 + 1) * 1000
            for (i in 0..2) hits.add(Hit("the edge of Mania", first + i * 1000, OUTSIDE[tier], 0.9 - i * 0.3))
        }
        return hits
    }

    /** "Took 6❤ from Mania!" says exactly when it hit, so the next ones are timed by it. */
    fun tookHit(self: LocalPlayer, hearts: Double, what: String, now: Long) {
        when (what) {
            "Twinclaws" -> {
                val off = now - clawsLand(self)
                if (abs(off) < LEARN_MS) clawsLate += off / 3
            }
            // standing outside the circle says the same, for less
            "Mania" -> if (hearts > OUTSIDE[tier]) {
                val off = pulses().map { now - it }.minBy { abs(it) }
                // later on it's from stepping onto the coal
                if (abs(off) < PULSE_LEARN_MS) pulseLate += off / 2
            }
        }
    }

    /** For the log: where the last countdowns say we are. */
    fun state(self: LocalPlayer, now: Long): String {
        val pulse = if (mania.running) ", nearest pulse ${pulses().map { it - now }.minBy { abs(it) }}ms, ring ${timeToRing(self, 5.0).toInt()}ms away" else ""
        return "T$tier, Twinclaws ${clawsLand(self) - now}ms$pulse, late by $clawsLate/$pulseLate"
    }

    private fun pulses(): List<Long> {
        val start = mania.endsAt - MANIA_MS
        if (pulseAt in start..mania.endsAt + PULSE_EVERY_MS) return (-PULSES..PULSES).map { pulseAt + it * PULSE_EVERY_MS }.filter { it in start + 2000..mania.endsAt + 1000 }
        return (1..PULSES).map { start + it * PULSE_EVERY_MS + pulseLate }
    }

    /** Chance of still being in it when we need [need] ms to get clear and have [left]. */
    fun late(need: Double, left: Long) = if (need <= 0) 0.0 else ((need - left + 300) / 600).coerceIn(0.0, 1.0)

    /** Milliseconds until we could stand on the safe ring, which is green terracotta; 0 when we're on it. */
    private fun timeToRing(self: LocalPlayer, speed: Double): Double {
        val level = self.level()
        var at = self.position()
        var air = 0
        if (!self.onGround()) {
            // where a knock or a jump puts us down
            var move = self.deltaMovement
            while (air < AIR_TICKS) {
                val next = at.add(move)
                if (move.y < 0 && !level.getBlockState(BlockPos.containing(next)).getCollisionShape(level, BlockPos.containing(next)).isEmpty) break
                at = next
                move = Vec3(move.x * 0.91, (move.y - 0.08) * 0.98, move.z * 0.91)
                air++
            }
        }
        return air * 50 + walkToRing(level, at, speed)
    }

    /** The same from where Twinclaws would put us: straight away from him, always as far. */
    private fun backToRing(self: LocalPlayer, boss: Vec3, speed: Double): Double {
        val away = self.position().subtract(boss).multiply(1.0, 0.0, 1.0).normalize().scale(KNOCK_BLOCKS)
        val walk = walkToRing(self.level(), self.position().add(away), speed)
        return if (walk == 0.0) 0.0 else KNOCK_AIR_MS + walk
    }

    private fun walkToRing(level: Level, at: Vec3, speed: Double): Double {
        val feet = BlockPos.containing(at)
        var nearest = Double.MAX_VALUE
        for (pos in BlockPos.betweenClosed(feet.offset(-RING_LOOK, -3, -RING_LOOK), feet.offset(RING_LOOK, 1, RING_LOOK))) {
            val out = hypot(max(0.0, abs(pos.x + 0.5 - at.x) - 0.5), max(0.0, abs(pos.z + 0.5 - at.z) - 0.5))
            if (out < nearest && level.getBlockState(pos).block == Blocks.DYED_TERRACOTTA.green()) nearest = out
        }
        return when (nearest) {
            0.0 -> 0.0
            Double.MAX_VALUE -> RING_LOOK / speed * 1000
            else -> REACT_MS + nearest / speed * 1000
        }
    }

    companion object {
        // hearts by tier, from the wiki and the fight's own damage lines
        private val CLAWS = doubleArrayOf(0.0, 0.0, 3.0, 5.0, 6.0, 8.0)
        private val PULSE = doubleArrayOf(0.0, 2.0, 3.0, 5.0, 6.0, 15.0)
        private val OUTSIDE = doubleArrayOf(0.0, 3.0, 3.0, 3.0, 3.0, 6.0)
        private val ORDER = doubleArrayOf(0.0, 0.0, 0.0, 4.0, 5.0, 20.0)
        private const val SLAM = 5.0

        private const val CLAWS_EVERY_MS = 7050L
        // the line he throws them along is set this long before his countdown ends
        private const val AIM_MS = 30L
        // they'd have left his middle this long before it ends, at 15 blocks a second
        private const val LAUNCH_MS = 250L
        private const val CLAWS_SPEED = 15.0
        private const val CLAWS_FLY_MS = 900L
        private const val CLAWS_SHOW_MS = 1800L
        private const val MANIA_MS = 26_000L
        private const val PULSES = 8
        const val PULSE_EVERY_MS = 3250L
        private const val CIRCLE = 13.0
        // from take-off to landing
        private const val SLAM_MS = 6850L
        private const val SLAM_REACH = 5.0
        private const val ORDER_MS = 2000L
        private const val ORDER_LATE_MS = 600L

        private const val KNOCK_MS = 1500L
        // measured: 4 of 16 knocks that started on a ring ended off it
        private const val KNOCKED_OFF = 0.25
        const val KNOCK_BLOCKS = 1.5
        const val KNOCK_AIR_MS = 450.0
        private const val NEXT_RING = 0.15
        private const val REACT_MS = 150.0
        private const val RING_LOOK = 8
        private const val AIR_TICKS = 20
        private const val BLOCKS_PER_SPEED = 43.17
        private const val COAL_MS = 1000L
        private const val KNOCK_OFF_MS = 400L
        private const val PULSE_LEARN_MS = 200L
        private const val LEARN_MS = 600L
        private const val LOOK_MS = 250L
        private const val LOST_MS = 3000L
    }
}

private val ORDER_TEXT = Regex("\\b(CLICK UP|CLICK DOWN|JUMP|SNEAK)\\b", RegexOption.IGNORE_CASE)

/** Milliseconds there and back, as Odin measures it. */
internal val ping get() = (if (ServerUtils.averagePing > 0) ServerUtils.averagePing else 100).coerceAtMost(500).toLong()

/** An Impel order is on screen; it goes as soon as it's done or failed. */
internal fun impelled(): Boolean {
    val hud = mc.gui.hud
    val title = hud.title ?: return false
    if (hud.titleTime <= hud.titleFadeOutTime) return false
    return ORDER_TEXT.containsMatchIn("${title.string} ${hud.subtitle?.string.orEmpty()}".noControlCodes)
}

/** The "<name>'s SLAYER BOSS" line over our own boss, [old] for as long as it's there. */
internal fun ourNameTag(self: LocalPlayer, old: Entity?): Entity? {
    fun ours(tag: Entity) = SlayerBoss.nametagText(tag)?.let(SlayerBoss::parseOwner).equals(self.name.string, true)
    return old?.takeIf { !it.isRemoved && ours(it) }
        ?: self.level().getEntities(self, AABB.ofSize(self.position(), 48.0, 48.0, 48.0), ::ours).firstOrNull()
}
