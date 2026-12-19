package com.ashyaddon.features.slayer

import com.ashyaddon.utils.NickLookups
import com.ashyaddon.utils.RotationUtils
import com.ashyaddon.utils.SlayerBoss
import com.ashyaddon.utils.SmoothAim
import com.ashyaddon.utils.path.Ground
import com.ashyaddon.utils.path.PathWalker
import com.odtheking.odin.OdinMod.mc
import com.odtheking.odin.utils.noControlCodes
import net.minecraft.client.KeyMapping
import net.minecraft.client.player.ClientInput
import net.minecraft.client.player.LocalPlayer
import net.minecraft.core.component.DataComponents
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.decoration.ArmorStand
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.ClipContext
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.EntityHitResult
import net.minecraft.world.phys.Vec3
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.random.Random

/** Walks, aims and clicks through a tier IV Bloodfiend, letting go for Mania and Impel. */
internal class VampireFight(
    private val cps: () -> Double,
    private val aimSpeed: () -> Double,
    private val slamLock: () -> Double,
    private val phaseSkip: () -> Double
) {
    private val aim = SmoothAim { 6 / aimSpeed() }
    private val walker = PathWalker()
    private var held: Entity? = null
    private var otherTicks = 0
    private var nextClick = 0L
    private var lastHit = 0L
    private var left = true
    private var otherAim = false

    private var springs: List<Entity> = emptyList()
    private var clotgoyles: Map<Int, Entity> = emptyMap()
    private val skulls = HashMap<Int, Vec3>()
    private val seen = HashMap<Int, Boolean>()
    private var airTicks = 0
    private var floorY = Double.MAX_VALUE
    private var escape: Vec3? = null

    private val unreachable = HashSet<Int>()
    private var triedSince = 0L

    fun reset() {
        letGo()
        walker.reset()
        held = null
        skulls.clear()
        clotgoyles = emptyMap()
        seen.clear()
        airTicks = 0
        floorY = Double.MAX_VALUE
        escape = null
        unreachable.clear()
    }

    fun letGo() {
        walker.stop()
        aim.stop()
    }

    fun frame(self: LocalPlayer, partialTick: Float) = aim.frame(self, partialTick)

    fun tick(self: LocalPlayer, sighting: SlayerBoss.Sighting?) {
        if (sighting == null) return letGo()
        val boss = sighting.body()
        val mania = inMania(sighting)
        look(self, sighting, mania)
        if (otherAim || mania || impelled()) return letGo()
        if (springs.isNotEmpty()) return engage(self, springs, true)
        val living = clotgoyles.values.filter { seen[it.id] == false }
        if (airTicks < UP_TICKS) return engage(self, living.ifEmpty { listOf(boss) }, false)

        // Stonewrath: he aims at us from the air, so stand on the skulls until he locks on, then get out
        val place = when {
            airTicks > slamLock() * 20 -> escape ?: clearestWay(self).also { escape = it }
            skulls.isNotEmpty() -> pile(self)
            else -> null
        }
        if (place != null) walker.walk(self, place, 0.4)
        if (living.isNotEmpty()) engage(self, living, false, walk = place == null)
        else {
            aim.stop()
            if (place == null) walker.stop()
        }
    }

    /** Keeps track of what's around the boss, also while we've let go of the controls. */
    private fun look(self: LocalPlayer, sighting: SlayerBoss.Sighting, mania: Boolean) {
        val boss = sighting.body()
        val near = self.level().getEntities(self, boss.boundingBox.inflate(FIGHT_RANGE)) { ours(it, boss) }
        // he can be killed from here before anything new he brings out matters
        val lastPhase = sighting.health() in 0.0..<phaseSkip()
        springs = near.filter { isSpring(it) && !seen.getOrPut(it.id) { lastPhase } }

        val now = near.filter { it !is LivingEntity || it is ArmorStand }
            .filter { tag -> SlayerBoss.nametagText(tag)?.let { "Clotgoyle" in it && "Cadaver" !in it } == true }
            .mapNotNull { bodyUnder(it, boss) }.associateBy { it.id }
        now.keys.forEach {
            seen.getOrPut(it) { lastPhase }
            skulls.remove(it)
        }
        // a dead one leaves its skull where it stood
        for ((id, entity) in clotgoyles) if (id !in now) skulls[id] = entity.position()
        clotgoyles = now

        val at = boss.position()
        // give up on a slam that never comes down
        if (airTicks > SLAM_TICKS) airTicks = 0
        // once he's up he counts from where he took off: he can fly into the room above
        if (airTicks == 0) Ground(self.level()).below(at).let { if (it !== at && at.y - it.y <= UP) floorY = it.y }
        if (!mania && at.y - floorY > UP) airTicks++
        else {
            // the slam is over: what it missed gets back up as a new Clotgoyle
            if (airTicks >= UP_TICKS) skulls.clear()
            airTicks = 0
            escape = null
        }
    }

    /** The server sets you back if you walk by the camera while something else sends it another rotation, so the fight waits for that to end. */
    fun sentMotion(self: LocalPlayer) {
        otherAim = abs(RotationUtils.wrapDegrees(self.yRotLast - self.yRot)) > 0.01f || abs(self.xRotLast - self.xRot) > 0.01f
    }

    fun steer(self: LocalPlayer, input: ClientInput) = walker.steer(self, input)

    /** Goes to [spot] and kills the vampires around it as they come; true once we're there. */
    fun hunt(self: LocalPlayer, spot: Vec3): Boolean {
        val there = inArea(self, spot)
        if (otherAim) {
            letGo()
            return there
        }
        val around = AABB.ofSize(spot, AREA * 2, AREA_HEIGHT * 4, AREA * 2)
        val vampires = self.level().getEntities(self, around) { VAMPIRE.containsMatchIn(SlayerBoss.nametagText(it).orEmpty()) }
            .mapNotNull { bodyUnder(it, null) }.filter { inArea(it, spot) && it.id !in unreachable }
        if (there && vampires.isNotEmpty()) {
            val before = held
            val now = System.currentTimeMillis()
            engage(self, vampires, false)
            if (held !== before || lastHit >= now) triedSince = now
            else if (now - triedSince > GIVE_UP_MS) held?.let { unreachable.add(it.id) }
            return true
        }
        walker.walk(self, spot, 1.0)
        walker.yaw?.let { aim.along(it) } ?: aim.stop()
        return there
    }

    private fun inArea(entity: Entity, spot: Vec3) = flat(entity.position(), spot) <= AREA && abs(entity.y - spot.y) <= AREA_HEIGHT

    private fun engage(self: LocalPlayer, targets: List<Entity>, bothButtons: Boolean, walk: Boolean = true) {
        val target = pick(self, targets)
        if (walk) walker.walk(self, target.position(), STAND_OFF)
        aim.at(target)
        val now = System.currentTimeMillis()
        val hit = (mc.hitResult as? EntityHitResult)?.entity
        if (hit in targets) lastHit = now
        // a right click into the air could use the weapon's ability, so the spring has to be under the crosshair
        else if (bothButtons || hit != null || !nearCrosshair(self, target)) return
        if (now < nextClick) return
        KeyMapping.click(if (left || !bothButtons) mc.options.keyAttack.key else mc.options.keyUse.key)
        left = !left
        nextClick = now + (1000 / cps() * (0.8 + Random.nextDouble() * 0.4)).toLong()
    }

    private fun nearCrosshair(self: LocalPlayer, target: Entity): Boolean {
        val eye = self.eyePosition
        val closest = RotationUtils.closestPoint(target.boundingBox, eye)
        if (eye.distanceTo(closest) > SWING_RANGE || !self.hasLineOfSight(target)) return false
        val look = RotationUtils.look(eye, Vec3(target.x, closest.y, target.z))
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
    private fun pile(self: LocalPlayer): Vec3 {
        val all = skulls.values.toList()
        val near = all.filter { flat(it, self.position()) <= SLAM_WALK }.ifEmpty { all }
        val group = near.map { one -> near.filter { flat(it, one) <= PILE_RADIUS } }.maxBy { it.size }
        return Vec3(group.sumOf { it.x } / group.size, group[0].y, group.sumOf { it.z } / group.size)
    }

    /** The end of the longest open run out of the slam. */
    private fun clearestWay(self: LocalPlayer): Vec3 {
        val from = self.position().add(0.0, 0.6, 0.0)
        return (0 until 8).map { i ->
            val to = from.add(RotationUtils.dir(i * 45f, 0f).scale(ESCAPE))
            self.level().clip(ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, self)).location
        }.maxBy { flat(it, from) }
    }

    /** Someone else's fight next door has its own springs and Clotgoyles. */
    private fun ours(entity: Entity, boss: Entity) = SlayerBoss.sightings().none {
        it.part() == SlayerBoss.Part.BLOODFIEND && it.body() !== boss && flat(it.body().position(), entity.position()) < flat(boss.position(), entity.position())
    }

    private fun bodyUnder(tag: Entity, boss: Entity?): Entity? {
        val column = AABB(tag.x - 1, tag.y - 3.5, tag.z - 1, tag.x + 1, tag.y + 0.5, tag.z + 1)
        return tag.level().getEntities(tag, column) { it is LivingEntity && it !is ArmorStand && it !== boss && it.isAlive && !isRealPlayer(it) }
            .minByOrNull { flat(it.position(), tag.position()) }
    }

    /** Mobs that look like players have made-up ids, which aren't version 4. */
    private fun isRealPlayer(entity: Entity) = entity is Player && entity.uuid.version() == 4

    private fun isSpring(entity: Entity): Boolean {
        if (entity !is ArmorStand || !entity.isAlive || entity.boundingBox.size <= 0.0) return false
        val textures = entity.getItemBySlot(EquipmentSlot.HEAD).get(DataComponents.PROFILE)?.partialProfile()?.properties()?.get("textures") ?: return false
        return NickLookups.skinHash(textures) == SPRING_SKIN
    }

    private fun inMania(boss: SlayerBoss.Sighting) = boss.status().any { "MANIA" in SlayerBoss.nametagText(it).orEmpty().uppercase() }

    private fun flat(a: Vec3, b: Vec3) = hypot(a.x - b.x, a.z - b.z)

    /** An Impel order is on screen; it goes as soon as it's done or failed. */
    private fun impelled(): Boolean {
        val hud = mc.gui.hud
        val title = hud.title ?: return false
        if (hud.titleTime <= hud.titleFadeOutTime) return false
        return ORDER.containsMatchIn("${title.string} ${hud.subtitle?.string.orEmpty()}".noControlCodes)
    }

    private companion object {
        // skull texture of the Killer Spring's candles
        const val SPRING_SKIN = "77f7a7bc8ac86f23ca7bf98afeb76960227e1832fe209a3026f6ceb8bde74f54"
        const val FIGHT_RANGE = 24.0
        // higher than a jump or a knock goes
        const val UP = 1.5
        const val UP_TICKS = 4
        const val SLAM_TICKS = 200
        const val SLAM_WALK = 10.0
        const val PILE_RADIUS = 4.0
        const val ESCAPE = 7.0
        const val STAND_OFF = 1.5
        const val SWITCH_TICKS = 3
        // a little past reach, and degrees off the middle of the target
        const val SWING_RANGE = 4.0
        const val SWING_FOV = 25f
        const val AREA = 20.0
        const val AREA_HEIGHT = 3.0
        const val GIVE_UP_MS = 10_000L
        val VAMPIRE = Regex("\\b(Thrall|Fledgling|Splatter|Vampire)\\b", RegexOption.IGNORE_CASE)
        val ORDER = Regex("\\b(CLICK UP|CLICK DOWN|JUMP|SNEAK)\\b", RegexOption.IGNORE_CASE)
    }
}
