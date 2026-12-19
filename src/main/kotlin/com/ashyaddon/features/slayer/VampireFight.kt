package com.ashyaddon.features.slayer

import com.ashyaddon.utils.NickLookups
import com.ashyaddon.utils.RotationUtils
import com.ashyaddon.utils.SlayerBoss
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
import kotlin.math.min
import kotlin.random.Random

/** Walks, aims and clicks through a tier IV Bloodfiend, letting go for Mania and Impel. */
internal class VampireFight(
    private val cps: () -> Double,
    private val aimSpeed: () -> Double,
    private val slamLock: () -> Double
) {
    private val carry = FloatArray(2)
    private val walker = PathWalker()
    private var nextClick = 0L
    private var left = true
    private var airTicks = 0
    private var escape: Vec3? = null
    private var otherAim = false

    fun reset() {
        letGo()
        walker.reset()
        airTicks = 0
        escape = null
    }

    fun letGo() {
        walker.stop()
        carry.fill(0f)
    }

    fun tick(self: LocalPlayer, sighting: SlayerBoss.Sighting?) {
        if (sighting == null || otherAim || inMania(sighting) || impelled()) return letGo()
        val boss = sighting.body()
        val near = self.level().getEntities(self, boss.boundingBox.inflate(FIGHT_RANGE)) { ours(it, boss) }
        val springs = near.filter { isSpring(it) }
        if (springs.isNotEmpty()) return engage(self, springs, true)

        val tags = near.filter { it !is LivingEntity || it is ArmorStand }.mapNotNull { tag -> SlayerBoss.nametagText(tag)?.let { tag to it } }
        val cadavers = tags.filter { "Cadaver" in it.second }.map { it.first.position() }
        val clotgoyles = tags.filter { "Clotgoyle" in it.second && "Cadaver" !in it.second }.mapNotNull { bodyUnder(it.first, boss) }

        // he only goes up for the slam after clotting, so without either of them this is his bat form
        val slamming = boss.y > self.y + SLAM_HEIGHT && (cadavers.isNotEmpty() || clotgoyles.isNotEmpty())
        if (!slamming) {
            airTicks = 0
            escape = null
            return engage(self, clotgoyles.ifEmpty { listOf(boss) }, false)
        }
        airTicks++
        val place = when {
            airTicks > slamLock() * 20 -> escape ?: clearestWay(self).also { escape = it }
            cadavers.isNotEmpty() -> pile(cadavers)
            else -> null
        }
        if (place != null) walker.walk(self, place, 0.4)
        if (clotgoyles.isNotEmpty()) engage(self, clotgoyles, false, walk = place == null)
    }

    /** The server sets you back if you walk by the camera while something else sends it another rotation, so the fight waits for that to end. */
    fun sentMotion(self: LocalPlayer) {
        otherAim = abs(RotationUtils.wrapDegrees(self.yRotLast - self.yRot)) > 0.01f || abs(self.xRotLast - self.xRot) > 0.01f
    }

    fun steer(self: LocalPlayer, input: ClientInput) = walker.steer(self, input)

    /** Goes to [spot] and kills the vampires around it. */
    fun hunt(self: LocalPlayer, spot: Vec3) {
        if (otherAim) return letGo()
        val around = AABB.ofSize(spot, AREA * 2, AREA, AREA * 2)
        val vampires = self.level().getEntities(self, around) { VAMPIRE.containsMatchIn(SlayerBoss.nametagText(it).orEmpty()) }.mapNotNull { bodyUnder(it, null) }
        if (vampires.isNotEmpty() && self.position().distanceTo(spot) <= AREA) return engage(self, vampires, false)
        walker.walk(self, spot, 1.0)
        walker.yaw?.let { turn(self, it, WALK_PITCH) }
    }

    private fun engage(self: LocalPlayer, targets: List<Entity>, bothButtons: Boolean, walk: Boolean = true) {
        val eye = self.eyePosition
        val target = targets.minBy { it.boundingBox.distanceToSqr(eye) }
        if (walk) walker.walk(self, target.position(), STAND_OFF)
        aimAt(self, target.boundingBox)
        val now = System.currentTimeMillis()
        val hit = (mc.hitResult as? EntityHitResult)?.entity
        if (now < nextClick || hit !in targets) return
        KeyMapping.click(if (left || !bothButtons) mc.options.keyAttack.key else mc.options.keyUse.key)
        left = !left
        nextClick = now + (1000 / cps() * (0.8 + Random.nextDouble() * 0.4)).toLong()
    }

    private fun aimAt(self: LocalPlayer, box: AABB) {
        val eye = self.eyePosition
        val height = box.maxY - box.minY
        val want = RotationUtils.look(eye, Vec3(box.center.x, eye.y.coerceIn(box.minY + height * 0.35, box.minY + height * 0.75), box.center.z))
        turn(self, want[0], want[1])
    }

    private fun turn(self: LocalPlayer, yaw: Float, pitch: Float) {
        val factor = min(1f, (aimSpeed() / 100).toFloat() * (0.85f + Random.nextFloat() * 0.3f))
        val toYaw = self.yRot + RotationUtils.wrapDegrees(yaw - self.yRot) * factor
        val toPitch = self.xRot + (pitch - self.xRot) * factor
        val next = RotationUtils.snapStep(self.yRot, self.xRot, toYaw, toPitch, MAX_TURN, MAX_TURN * 0.6f, carry)
        self.yRot = next[0]
        self.xRot = next[1]
    }

    /** The middle of the biggest group of cadavers one slam could cover. */
    private fun pile(cadavers: List<Vec3>): Vec3 {
        val group = cadavers.map { one -> cadavers.filter { flat(it, one) <= PILE_RADIUS } }.maxBy { it.size }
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
        if (entity !is ArmorStand || entity.boundingBox.size <= 0.0) return false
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
        const val SLAM_HEIGHT = 3.0
        const val PILE_RADIUS = 4.0
        const val ESCAPE = 7.0
        const val STAND_OFF = 1.5
        const val AREA = 12.0
        const val WALK_PITCH = 12f
        const val MAX_TURN = 30f
        val VAMPIRE = Regex("\\b(Thrall|Fledgling|Splatter|Vampire)\\b", RegexOption.IGNORE_CASE)
        val ORDER = Regex("\\b(CLICK UP|CLICK DOWN|JUMP|SNEAK)\\b", RegexOption.IGNORE_CASE)
    }
}
