package com.ashyaddon.features.slayer

import com.ashyaddon.utils.NickLookups
import com.ashyaddon.utils.SlayerBoss
import com.ashyaddon.utils.path.Ground
import com.odtheking.odin.OdinMod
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
internal class BossWatch(private val slamLock: () -> Double, private val phaseSkip: () -> Double) {
    private class Skull(val at: Vec3, val tick: Int)

    var springs: List<Entity> = emptyList()
        private set
    /** The living ones worth killing. */
    var clotgoyles: List<Entity> = emptyList()
        private set
    /** What dead Clotgoyles left behind. They get back up unless a slam lands on them. */
    var skulls: List<Vec3> = emptyList()
        private set
    var mania = false
        private set
    /** On his feet, so he can be walked at and hit. */
    var standing = true
        private set
    var stonewrath = false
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
    private val ignored = HashMap<Int, Boolean>()
    private var health = Double.MAX_VALUE
    private var last: Vec3? = null
    private var lastFlier: Entity? = null
    private var floorY = Double.MAX_VALUE
    private var feetTicks = 0
    private var airTicks = 0
    private var high = false
    private var tagged = false
    private var rose = false
    private var wrathTicks = 0
    private var aimTicks = 0
    private var restUntil = 0
    private val clicks = SlamClicks()
    private val tagLog = TagLog()
    private var missing = 0
    private var ticks = 0

    fun reset() {
        springs = emptyList()
        clotgoyles = emptyList()
        skulls = emptyList()
        alive = emptyMap()
        died.clear()
        ignored.clear()
        health = Double.MAX_VALUE
        mania = false
        missing = 0
        restUntil = 0
        clicks.reset()
        tagLog.reset()
        ticks = 0
        lose()
    }

    private fun lose() {
        standing = true
        airTicks = 0
        high = false
        stonewrath = false
        locked = false
        tagged = false
        bat = null
        landing = null
        last = null
        lastFlier = null
        floorY = Double.MAX_VALUE
        feetTicks = 0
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
        bat = if (shown) null else body as? Bat ?: findBat(self)
        // with his body gone the tags over him get matched to whatever mob is near, so go by the name tag itself
        val flier = bat ?: if (body is Player) body else sighting?.label()
        val at = (if (flier != null && flier !is LivingEntity || flier is ArmorStand) flier.position().subtract(0.0, TAG_HEIGHT, 0.0) else flier?.position()) ?: last ?: return
        val moved = last?.takeIf { flier != null && flier === lastFlier }?.let { at.subtract(it) } ?: Vec3.ZERO
        last = at
        lastFlier = flier

        val ground = Ground(self.level())
        val floor = ground.below(at).takeIf { it !== at }
        follow(at, floor, shown)
        surroundings(self, at, body, ground)
        slam(self)
        landing = if (standing) at else {
            val ahead = at.add(moved.x * LEAD, 0.0, moved.z * LEAD)
            ground.below(ahead).takeIf { it !== ahead } ?: floor ?: at
        }
        if (!standing && airTicks % LOG_TICKS == 1) record(self, "off the ground for $airTicks ticks")
        if (airTicks > LOST_TICKS) if (shown) floorY = at.y else lose()
    }

    private fun follow(at: Vec3, floor: Vec3?, shown: Boolean) {
        // counted from where he took off, since he can fly up into the room above; a few ticks on a floor means he's landed on that one
        feetTicks = if (shown && floor != null && at.y - floor.y < ON_FLOOR) feetTicks + 1 else 0
        if (feetTicks >= LANDED_TICKS || shown && airTicks == 0 && floor != null && at.y - floor.y <= UP) floorY = floor!!.y
        standing = mania || shown && at.y - floorY <= UP
        if (standing) {
            airTicks = 0
            high = false
        } else {
            airTicks++
            if (bat == null && at.y - floorY > SLAM_HEIGHT) high = true
        }
    }

    /** Any one sign will do: his name tag says so, the clicks climb, or he's seen well up in the air. */
    private fun slam(self: LocalPlayer) {
        if (!stonewrath) {
            val sign = if (tagged) "name tag" else if (clicks.climbing) "clicks" else if (high) "height" else return
            if (mania || ticks < restUntil) return
            stonewrath = true
            locked = false
            rose = false
            wrathTicks = 0
            aimTicks = 0
            record(self, "Stonewrath by $sign")
        }
        wrathTicks++
        if (airTicks >= ROSE_TICKS) rose = true
        if (!standing || clicks.climbing) aimTicks++
        // with the clicks to go by, the time is only there in case their end is missed
        if (!locked && (clicks.levelled || aimTicks > slamLock() * 20 + if (clicks.climbing) SPARE_TICKS else 0)) {
            locked = true
            record(self, "locked on after $aimTicks ticks")
        }
        val landed = rose && standing
        if (!landed && wrathTicks < LOST_TICKS && (tagged || clicks.climbing || !standing)) return
        stonewrath = false
        if (!landed && !locked) return
        // what the slam missed gets back up as a new Clotgoyle
        died.clear()
        restUntil = ticks + REST_TICKS
    }

    /** A sound the server played. Ones from someone else's fight are left out. */
    fun hear(self: LocalPlayer, sound: String, pitch: Float, from: Vec3) {
        val at = last ?: return
        val near = minOf(from.distanceTo(at), from.distanceTo(self.position()))
        val others = SlayerBoss.sightings().filter { it.part() == SlayerBoss.Part.BLOODFIEND && !it.mine() }
        if (near <= HEAR && others.none { it.body().position().distanceTo(from) < near }) clicks.hear(sound, pitch)
    }

    private fun surroundings(self: LocalPlayer, at: Vec3, body: Entity?, ground: Ground) {
        val near = self.level().getEntities(self, AABB.ofSize(at, RANGE * 2, RANGE * 2, RANGE * 2)) { ours(it, at, body) }
        // he can be killed from here before anything new he brings out matters
        val lastPhase = health < phaseSkip()
        springs = near.filter { isSpring(it) && !ignored.getOrPut(it.id) { lastPhase } }

        val tags = near.filter { it !is LivingEntity || it is ArmorStand }
            .mapNotNull { tag -> SlayerBoss.nametagText(tag)?.let { tag to it } }
        tagLog.update(tags.filter { (tag, text) -> text.isNotEmpty() && (flat(tag.position(), at) <= TAG_RANGE || "Clotgoyle" in text) }.associate { (tag, text) -> tag.id to text }, ticks, health)
        tagged = tags.any { (_, text) -> "STONEWRATH" in text.uppercase() }
        val now = tags.filter { (_, text) -> "Clotgoyle" in text && "Cadaver" !in text }
            .mapNotNull { (tag, _) -> bodyUnder(tag, body) }.associateBy { it.id }
        now.keys.forEach {
            ignored.getOrPut(it) { lastPhase }
            died.remove(it)
        }
        for ((id, entity) in alive) if (id !in now && ignored[id] == false) died[id] = Skull(entity.position(), ticks)
        alive = now
        clotgoyles = now.values.filter { ignored[it.id] == false }

        died.values.removeIf { ticks - it.tick > SKULL_TICKS }
        val labelled = tags.filter { (_, text) -> "Cadaver" in text }.map { (tag, _) -> ground.below(tag.position()) }
        skulls = if (lastPhase && died.isEmpty()) emptyList() else labelled.ifEmpty { died.values.map { it.at } }
    }

    private fun findBat(self: LocalPlayer): Entity? {
        bat?.takeIf { it.isAlive }?.let { return it }
        val from = last ?: return null
        return self.level().getEntitiesOfClass(Bat::class.java, AABB.ofSize(from, BAT_RANGE * 2, BAT_RANGE * 2, BAT_RANGE * 2)) { it.isAlive }
            .minByOrNull { it.position().distanceToSqr(from) }
    }

    /** Someone else's fight next door has its own springs and Clotgoyles. */
    private fun ours(entity: Entity, at: Vec3, body: Entity?) = SlayerBoss.sightings().none {
        it.part() == SlayerBoss.Part.BLOODFIEND && it.body() !== body && !it.owned() &&
            flat(it.body().position(), entity.position()) < flat(at, entity.position())
    }

    private fun isSpring(entity: Entity): Boolean {
        if (entity !is ArmorStand || !entity.isAlive || entity.boundingBox.size <= 0.0) return false
        val textures = entity.getItemBySlot(EquipmentSlot.HEAD).get(DataComponents.PROFILE)?.partialProfile()?.properties()?.get("textures") ?: return false
        return NickLookups.skinHash(textures) == SPRING_SKIN
    }

    /** Writes what's around him to the game log: no source says what Stonewrath and the bat look like to the client. Leaves players out. */
    fun record(self: LocalPlayer, why: String) {
        val at = last ?: return
        val around = self.level().getEntities(self, AABB.ofSize(at, 16.0, 40.0, 16.0)) { !isRealPlayer(it) }.joinToString {
            val from = it.position().subtract(at)
            "${it.type.descriptionId.substringAfterLast('.')}${if (it.isInvisible) " (invisible)" else ""} '${SlayerBoss.nametagText(it).orEmpty()}' %.1f %.1f %.1f".format(from.x, from.y, from.z)
        }
        OdinMod.logger.info("[Vampire Macro] $why: boss ${lastFlier?.type?.descriptionId ?: "gone"}, ${"%.1f".format(at.y - floorY)} up, skulls ${skulls.size}, Clotgoyles ${clotgoyles.size}; $around; heard $clicks")
    }

    private companion object {
        // skull texture of the Killer Spring's candles
        const val SPRING_SKIN = "77f7a7bc8ac86f23ca7bf98afeb76960227e1832fe209a3026f6ceb8bde74f54"
        const val RANGE = 24.0
        const val BAT_RANGE = 10.0
        // higher than a jump or a knock goes
        const val UP = 1.5
        const val SLAM_HEIGHT = 3.0
        const val TAG_HEIGHT = 2.0
        const val TAG_RANGE = 3.0
        const val ROSE_TICKS = 4
        const val SPARE_TICKS = 20
        const val REST_TICKS = 40
        const val HEAR = 20.0
        const val ON_FLOOR = 0.1
        const val LANDED_TICKS = 5
        const val LOST_TICKS = 200
        const val MANIA_TICKS = 20
        const val SKULL_TICKS = 400
        const val LEAD = 3.0
        const val LOG_TICKS = 10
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
