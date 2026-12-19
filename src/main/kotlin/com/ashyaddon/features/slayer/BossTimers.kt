package com.ashyaddon.features.slayer

import com.ashyaddon.utils.SlayerBoss
import com.odtheking.odin.OdinMod.mc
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
    // how long after its countdown a hit shows up, learned from the damage lines
    private var clawsLate = 100L
    private var pulseLate = 300L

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
            val last = claws.endsAt + clawsLate
            if (last > now) {
                clawHits.add(last)
                hits.add(Hit("Twinclaws", last, CLAWS[tier], 1.0))
            }
            // the next one isn't up yet; it can come late but shows its countdown first
            val next = last + CLAWS_EVERY_MS
            if (!claws.running && now < next) {
                clawHits.add(max(next, now + CLAWS_SHOW_MS))
                hits.add(Hit("next Twinclaws", clawHits.last(), CLAWS[tier], 0.9))
            } else if (claws.running) hits.add(Hit("next Twinclaws", next, CLAWS[tier], 0.9))
        }
        val speed = self.getAttributeValue(Attributes.MOVEMENT_SPEED) * BLOCKS_PER_SPEED
        if (mania.running) {
            val pulses = pulses().filter { it > now }
            for ((i, at) in pulses.withIndex()) {
                val ring = if (i == 0) late(timeToRing(self, speed), at - now - ping) else NEXT_RING
                val claw = clawHits.firstOrNull { at - it in 0..KNOCK_MS }
                // the ring for a later pulse isn't there yet
                val knocked = if (claw == null) 0.0 else if (i > 0) KNOCKED_OFF else late(backToRing(self, boss.position(), speed), at - claw - ping)
                hits.add(Hit("Mania", at, PULSE[tier], maxOf(ring, knocked, 0.05)))
            }
        }
        if (stonewrath.endsAt > 0) {
            val at = stonewrath.endsAt + SLAM_MS
            val inside = SLAM_REACH - flat(boss.position(), self.position())
            if (at > now && inside > 0) hits.add(Hit("Stonewrath", at, SLAM, late(inside / speed * 1000, at - now - ping)))
        }
        if (orderAt > 0) {
            val at = orderAt + ORDER_MS
            // it's usually done well before this
            if (at > now) hits.add(Hit("Impel", at, ORDER[tier], if (at - now < ORDER_LATE_MS + ping) 0.8 else 0.05))
        }
        if (outsideSince > 0) {
            val first = outsideSince + ((now - outsideSince) / 1000 + 1) * 1000
            for (i in 0..2) hits.add(Hit("the edge of Mania", first + i * 1000, OUTSIDE[tier], 0.9 - i * 0.3))
        }
        return hits
    }

    /** "Took 6❤ from Mania!" says exactly when it hit, so the next ones are timed by it. */
    fun tookHit(hearts: Double, what: String, now: Long) {
        when (what) {
            "Twinclaws" -> {
                val off = now - claws.endsAt - clawsLate
                if (abs(off) < LEARN_MS) clawsLate += off / 3
            }
            // standing outside the circle says the same, for less
            "Mania" -> if (hearts > OUTSIDE[tier]) {
                val off = pulses().map { now - it }.minBy { abs(it) }
                if (abs(off) < LEARN_MS) pulseLate += off / 2
            }
        }
    }

    /** For the log: where the last countdowns say we are. */
    fun state(self: LocalPlayer, now: Long): String {
        val pulse = if (mania.running) ", nearest pulse ${pulses().map { it - now }.minBy { abs(it) }}ms, ring ${timeToRing(self, 5.0).toInt()}ms away" else ""
        return "T$tier, Twinclaws ${claws.endsAt + clawsLate - now}ms$pulse, late by $clawsLate/$pulseLate"
    }

    private fun pulses() = (1..PULSES).map { mania.endsAt - MANIA_MS + it * PULSE_EVERY_MS + pulseLate }

    /** Chance of still being in it when we need [need] ms to get clear and have [left]. */
    private fun late(need: Double, left: Long) = if (need <= 0) 0.0 else ((need - left + 300) / 600).coerceIn(0.0, 1.0)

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

    private companion object {
        // hearts by tier, from the wiki and the fight's own damage lines
        val CLAWS = doubleArrayOf(0.0, 0.0, 3.0, 5.0, 6.0, 8.0)
        val PULSE = doubleArrayOf(0.0, 2.0, 3.0, 5.0, 6.0, 15.0)
        val OUTSIDE = doubleArrayOf(0.0, 3.0, 3.0, 3.0, 3.0, 6.0)
        val ORDER = doubleArrayOf(0.0, 0.0, 0.0, 4.0, 5.0, 20.0)
        const val SLAM = 5.0

        const val CLAWS_EVERY_MS = 7050L
        const val CLAWS_SHOW_MS = 1800L
        const val MANIA_MS = 26_000L
        const val PULSES = 8
        const val PULSE_EVERY_MS = 3250L
        const val CIRCLE = 13.0
        // from take-off to landing
        const val SLAM_MS = 6850L
        const val SLAM_REACH = 5.0
        const val ORDER_MS = 2000L
        const val ORDER_LATE_MS = 600L

        const val KNOCK_MS = 1500L
        // measured: 4 of 16 knocks that started on a ring ended off it
        const val KNOCKED_OFF = 0.25
        const val KNOCK_BLOCKS = 1.5
        const val KNOCK_AIR_MS = 450.0
        const val NEXT_RING = 0.15
        const val REACT_MS = 150.0
        const val RING_LOOK = 8
        const val AIR_TICKS = 20
        const val BLOCKS_PER_SPEED = 43.17
        const val LEARN_MS = 600L
        const val LOOK_MS = 250L
        const val LOST_MS = 3000L
    }
}

private val ORDER_TEXT = Regex("\\b(CLICK UP|CLICK DOWN|JUMP|SNEAK)\\b", RegexOption.IGNORE_CASE)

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
