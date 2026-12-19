package com.ashyaddon.features.slayer

import com.ashyaddon.utils.NickLookups
import com.ashyaddon.utils.SlayerBoss
import com.ashyaddon.utils.path.Ground
import net.minecraft.client.player.LocalPlayer
import net.minecraft.core.component.DataComponents
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.ambient.Bat
import net.minecraft.world.entity.decoration.ArmorStand
import net.minecraft.world.entity.player.Player
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import kotlin.math.abs
import kotlin.math.hypot

/** Where the Bloodfiend is and what he has out, also while he's a bat, up in the air or has no body at all. */
internal class BossWatch(private val phaseSkip: () -> Double) {
    private class Skull(val at: Vec3, val tick: Int)

    var springs: List<Entity> = emptyList()
        private set
    /** Blood Ichors, which only his own Twinclaws can break, the oldest first. */
    var ichors: List<Entity> = emptyList()
        private set
    /** The living ones worth killing. */
    var clotgoyles: List<Entity> = emptyList()
        private set
    /** What dead Clotgoyles left behind. They get back up unless a slam lands on them. */
    var skulls: List<Vec3> = emptyList()
        private set
    var mania = false
        private set
    /** In his own body and in reach, so he can be walked at and hit. */
    var standing = true
        private set
    /** Up in the air for Stonewrath, aiming at us and then coming down. */
    var slamming = false
        private set
    /** He's picked where to slam, so it's time to get out. */
    var locked = false
        private set
    var bat: Entity? = null
        private set
    /** Where he'd come down from where he is now, or null if we've lost him. */
    var landing: Vec3? = null
        private set

    private var alive: Map<Int, Entity> = emptyMap()
    private val died = HashMap<Int, Skull>()
    // where ours died; a slam that misses lets them back up there
    private val graves = ArrayList<Skull>()
    // his own springs and Clotgoyles, and whether they came too late to matter
    private val ignored = HashMap<Int, Boolean>()
    private var clottingUntil = 0
    private var springUntil = 0
    private var ichorUntil = 0
    private val ichorSince = HashMap<Int, Int>()
    private var nameTag: Entity? = null
    private var health = Double.MAX_VALUE
    private var last: Vec3? = null
    private var lastFlier: Entity? = null
    private var floorY = Double.MAX_VALUE
    private var goneTicks = 0
    private var takeoffAt = 0
    private var airTicks = 0
    private val tagLog = TagLog()
    private var missing = 0
    private var ticks = 0

    fun reset() {
        springs = emptyList()
        ichors = emptyList()
        ichorSince.clear()
        ichorUntil = 0
        clotgoyles = emptyList()
        skulls = emptyList()
        alive = emptyMap()
        died.clear()
        graves.clear()
        ignored.clear()
        clottingUntil = 0
        springUntil = 0
        nameTag = null
        health = Double.MAX_VALUE
        mania = false
        missing = 0
        tagLog.reset()
        ticks = 0
        lose()
    }

    private fun lose() {
        standing = true
        slamming = false
        locked = false
        goneTicks = 0
        takeoffAt = 0
        airTicks = 0
        bat = null
        landing = null
        last = null
        lastFlier = null
        floorY = Double.MAX_VALUE
    }

    fun tick(self: LocalPlayer, sighting: SlayerBoss.Sighting?) {
        ticks++
        val body = sighting?.body()
        if (sighting == null) {
            if (++missing > MANIA_TICKS) mania = false
        } else {
            missing = 0
            mania = sighting.status().any { "MANIA" in SlayerBoss.nametagText(it).orEmpty().uppercase() }
            if (sighting.health() >= 0) health = sighting.health()
        }
        val shown = body is Player && !body.isInvisible
        nameTag = ourNameTag(self, nameTag)
        val named = nameTag?.position()
        bat = if (shown) null else body as? Bat ?: (named?.subtract(0.0, TAG_HEIGHT, 0.0) ?: last)?.let { findBat(self, it) }
        // with his body gone the tags over him get matched to whatever mob is near, so go by the name tag itself
        val flier = bat ?: if (body is Player) body else nameTag
        val at = (if (flier != null && flier !is LivingEntity || flier is ArmorStand) flier.position().subtract(0.0, TAG_HEIGHT, 0.0) else flier?.position()) ?: last ?: return
        val moved = last?.takeIf { flier != null && flier === lastFlier }?.let { at.subtract(it) } ?: Vec3.ZERO
        last = at
        lastFlier = flier

        val ground = Ground(self.level())
        val floor = ground.below(at).takeIf { it !== at }
        surroundings(self, at, body, ground, named)
        if (shown && !slamming && floor != null && at.y - floor.y <= UP) floorY = floor.y
        stonewrath(self, at)
        standing = mania || shown && !slamming
        landing = if (standing) at else {
            val ahead = at.add(moved.x * LEAD, 0.0, moved.z * LEAD)
            ground.below(ahead).takeIf { it !== ahead } ?: floor ?: at
        }
        goneTicks = if (shown || mania) 0 else goneTicks + 1
        if (goneTicks > LOST_TICKS) lose()
    }

    /** His tag counts down to the take-off. Then he aims at us for about 4 seconds, locks on with a lever click, and comes down 2.5 after that. */
    private fun stonewrath(self: LocalPlayer, at: Vec3) {
        if (!slamming) {
            // the height is for when we only start watching with him up there already
            if ((takeoffAt == 0 || ticks < takeoffAt) && (bat != null || at.y - floorY < HIGH)) return
            slamming = true
            locked = false
            takeoffAt = 0
            airTicks = 0
            record(self, "Stonewrath take-off")
        }
        airTicks++
        if (!locked && airTicks > LOCK_TICKS) lock(self, "time")
        if (airTicks < RISE_TICKS || at.y - floorY > UP && airTicks < SLAM_TICKS) return
        slamming = false
        // what the slam missed gets back up as a new Clotgoyle
        died.clear()
        record(self, "Stonewrath landed after $airTicks ticks")
    }

    private fun lock(self: LocalPlayer, sign: String) {
        locked = true
        record(self, "Stonewrath locked on by $sign after $airTicks ticks")
    }

    /** A sound the server played. */
    fun hear(self: LocalPlayer, sound: String, from: Vec3) {
        if (!slamming || locked || airTicks < AIM_TICKS || sound != "block.lever.click") return
        if (minOf(from.distanceTo(last ?: return), from.distanceTo(self.position())) <= HEAR) lock(self, "click")
    }

    private fun surroundings(self: LocalPlayer, at: Vec3, body: Entity?, ground: Ground, named: Vec3?) {
        val near = self.level().getEntities(self, AABB.ofSize(at, RANGE * 2, RANGE * 2, RANGE * 2))
        // he can be killed from here before anything new he brings out matters
        val lastPhase = health < phaseSkip()
        val tags = near.filter { it !is LivingEntity || it is ArmorStand }
            .mapNotNull { tag -> SlayerBoss.nametagText(tag)?.let { tag to it } }
        tagLog.update(tags.filter { (tag, text) -> text.any { !it.isDigit() } && (flat(tag.position(), at) <= TAG_RANGE || "Clotgoyle" in text) }.associate { (tag, text) -> tag.id to text }, ticks, health)
        // his timers sit right under his name
        val timers = tags.filter { (tag, _) -> if (named != null) flat(tag.position(), named) <= 1.0 else flat(tag.position(), at) <= TAG_RANGE }.map { it.second }
        seconds(STONEWRATH, timers)?.let { takeoffAt = ticks + (it * 20).toInt() + 1 }
        seconds(CLOTTING, timers)?.let { clottingUntil = ticks + (it * 20).toInt() + CLOT_TICKS }
        seconds(KILLER_SPRING, timers)?.let { if (it > SPRING_NEW) springUntil = ticks + 5 }

        seconds(ICHOR, timers)?.let { ichorUntil = ticks + (it * 20).toInt() + ICHOR_TICKS }
        // they kill us, so with no other boss around it doesn't take his countdown to call one ours
        val alone = SlayerBoss.sightings().none { it.part() == SlayerBoss.Part.BLOODFIEND && it.body() !== body && !it.owned() }
        val blood = near.filter { wears(it, ICHOR_SKIN) }
        if (alone || ticks <= ichorUntil) blood.forEach { claim(it, at, body, false) }
        for (one in blood) if (ignored[one.id] == false && ichorSince.putIfAbsent(one.id, ticks) == null)
            FightLog.say("[Vampire Macro] Blood Ichor ${one.id} at ${"%.1f %.1f %.1f".format(one.x, one.y, one.z)}, ${"%.1f".format(flat(one.position(), at))} from him")
        for (id in ichorSince.keys.filter { id -> blood.none { it.id == id } })
            FightLog.say("[Vampire Macro] Blood Ichor $id gone after ${"%.1f".format((ticks - ichorSince.remove(id)!!) / 20.0)}s")
        ichors = blood.filter { it.id in ichorSince }.sortedBy { ichorSince[it.id] }

        // something that can't be clicked isn't it
        val candles = near.filter { it.boundingBox.size > 0.0 && wears(it, SPRING_SKIN) }
        for (one in candles) {
            // the rest of a tower that's already his
            if (springs.any { flat(it.position(), one.position()) < 1.0 }) ignored.putIfAbsent(one.id, false)
            else if (ticks <= springUntil) claim(one, at, body, lastPhase)
        }
        springs = candles.filter { ignored[it.id] == false }
        val now = tags.filter { (_, text) -> "Clotgoyle" in text && "Cadaver" !in text }
            .mapNotNull { (tag, _) -> bodyUnder(tag, body) }.associateBy { it.id }
        for (one in now.values) if (ticks <= clottingUntil || graves.any { flat(it.at, one.position()) <= GRAVE }) claim(one, at, body, lastPhase)
        now.keys.forEach { died.remove(it) }
        for ((id, entity) in alive) if (id !in now && ignored[id] == false) Skull(entity.position(), ticks).let {
            died[id] = it
            graves.add(it)
        }
        alive = now
        // ones he has left behind aren't worth leaving him for
        clotgoyles = now.values.filter { ignored[it.id] == false && flat(it.position(), at) <= WITH_HIM }

        died.values.removeIf { ticks - it.tick > SKULL_TICKS }
        graves.removeIf { ticks - it.tick > SKULL_TICKS }
        val labelled = tags.filter { (_, text) -> "Cadaver" in text }.map { (tag, _) -> ground.below(tag.position()) }
        skulls = if (lastPhase && died.isEmpty()) emptyList() else labelled.ifEmpty { died.values.map { it.at } }
    }

    /** Seconds until this ichor goes off. */
    fun left(ichor: Entity) = ICHOR_SECONDS - (ticks - (ichorSince[ichor.id] ?: ticks)) / 20.0

    private fun seconds(move: Regex, timers: List<String>) = timers.firstNotNullOfOrNull { move.find(it) }?.let { it.groupValues[1].toDouble() }

    /** Marks a new mob as his. Whose it is can't be told later on: another boss has no body to go by while it's a bat. */
    private fun claim(one: Entity, at: Vec3, body: Entity?, late: Boolean) {
        // the basement is right under the castle, and other fights go on there
        if (abs(one.y - floorY) > FLOOR) return
        if (one.id !in ignored && one.tickCount <= NEW_TICKS && closest(one, at, body)) ignored[one.id] = late
    }

    /** The bat at [from]. Other bosses turn into bats too, and the castle has its own. */
    private fun findBat(self: LocalPlayer, from: Vec3): Entity? {
        val bats = self.level().getEntitiesOfClass(Bat::class.java, AABB.ofSize(from, BAT_RANGE * 2, BAT_RANGE * 2, BAT_RANGE * 2)) { it.isAlive }
        return bats.firstOrNull { it === bat } ?: bats.minByOrNull { it.position().distanceToSqr(from) }
    }

    /** Someone else's fight next door has its own springs and Clotgoyles. */
    private fun closest(entity: Entity, at: Vec3, body: Entity?) = SlayerBoss.sightings().none {
        it.part() == SlayerBoss.Part.BLOODFIEND && it.body() !== body && !it.owned() && entity.y - it.body().y <= FLOOR &&
            flat(it.body().position(), entity.position()) < flat(at, entity.position())
    }

    private fun wears(entity: Entity, skin: String): Boolean {
        if (entity !is ArmorStand || !entity.isAlive) return false
        val textures = entity.getItemBySlot(EquipmentSlot.HEAD).get(DataComponents.PROFILE)?.partialProfile()?.properties()?.get("textures") ?: return false
        return NickLookups.skinHash(textures) == skin
    }

    /** Writes a step of Stonewrath to the game log, next to the tags. */
    fun record(self: LocalPlayer, why: String) {
        val at = last ?: return
        val skull = skulls.minOfOrNull { flat(it, self.position()) }?.let { ", nearest %.1f away".format(it) }.orEmpty()
        FightLog.say("[Vampire Macro] $why: ${"%.1f".format(at.y - floorY)} up, ${clotgoyles.size} Clotgoyles, ${skulls.size} skulls$skull, us at ${"%.1f %.1f %.1f".format(self.x, self.y, self.z)}")
    }

    private companion object {
        // skull texture of the Killer Spring's candles
        const val SPRING_SKIN = "77f7a7bc8ac86f23ca7bf98afeb76960227e1832fe209a3026f6ceb8bde74f54"
        // and of the Blood Ichor, as SkyHanni knows it
        const val ICHOR_SKIN = "c0340923a6de4825a176813d133503eff186db0896e32b6704928c2a2bf68422"
        const val ICHOR_SECONDS = 25.0
        const val ICHOR_TICKS = 60
        const val RANGE = 24.0
        const val BAT_RANGE = 4.0
        // higher than a jump or a knock goes
        const val UP = 1.5
        const val TAG_HEIGHT = 2.0
        const val TAG_RANGE = 3.0
        const val HIGH = 8.0
        const val RISE_TICKS = 40
        const val AIM_TICKS = 50
        const val LOCK_TICKS = 90
        const val SLAM_TICKS = 160
        const val HEAR = 20.0
        const val LOST_TICKS = 200
        const val MANIA_TICKS = 20
        const val SKULL_TICKS = 600
        const val LEAD = 3.0
        // Clotgoyles show up until about 1.5 seconds after the countdown
        const val CLOT_TICKS = 50
        // the spring comes with the first moments of its 15 seconds
        const val SPRING_NEW = 13.0
        const val NEW_TICKS = 60
        const val GRAVE = 2.5
        const val FLOOR = 5.0
        const val WITH_HIM = 12.0
        val STONEWRATH = Regex("STONEWRATH ([\\d.]+)s")
        // Resurrect gets the dead ones back up
        val CLOTTING = Regex("(?:CLOTTING|RESURRECT) ([\\d.]+)s")
        val ICHOR = Regex("ICHOR ([\\d.]+)s")
        val KILLER_SPRING = Regex("KILLER SPRING ([\\d.]+)s")
    }
}

internal fun flat(a: Vec3, b: Vec3) = hypot(a.x - b.x, a.z - b.z)

/** Mobs that look like players have made-up ids, which aren't version 4. */
internal fun isRealPlayer(entity: Entity) = entity is Player && entity.uuid.version() == 4

/** The mob a name tag belongs to. */
internal fun bodyUnder(tag: Entity, boss: Entity?): Entity? {
    val column = AABB(tag.x - 1, tag.y - 3.5, tag.z - 1, tag.x + 1, tag.y + 0.5, tag.z + 1)
    return tag.level().getEntities(tag, column) { it is LivingEntity && it !is ArmorStand && it !is Bat && it !== boss && it.isAlive && !isRealPlayer(it) }
        .minByOrNull { flat(it.position(), tag.position()) }
}

/** Within a spot's reach and on its floor. */
internal fun inArea(entity: Entity, spot: Vec3, reach: Double) = flat(entity.position(), spot) <= reach && abs(entity.y - spot.y) <= 3.0
