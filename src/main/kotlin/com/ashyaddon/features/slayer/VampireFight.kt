package com.ashyaddon.features.slayer

import com.ashyaddon.utils.MoveFix
import com.ashyaddon.utils.NickLookups
import com.ashyaddon.utils.RotationUtils
import com.ashyaddon.utils.SlayerBoss
import com.odtheking.odin.OdinMod.mc
import net.minecraft.client.KeyMapping
import net.minecraft.client.player.ClientInput
import net.minecraft.client.player.LocalPlayer
import net.minecraft.core.component.DataComponents
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.decoration.ArmorStand
import net.minecraft.world.entity.player.Input
import net.minecraft.world.level.ClipContext
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.EntityHitResult
import net.minecraft.world.phys.Vec2
import net.minecraft.world.phys.Vec3
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min
import kotlin.random.Random

/** Walks, aims and clicks through a tier IV Bloodfiend, letting go for Mania and Impel. */
internal class VampireFight(
    private val cps: () -> Double,
    private val aimSpeed: () -> Double,
    private val impelPause: () -> Double,
    private val slamLock: () -> Double
) {
    private enum class Order { UP, DOWN, JUMP, SNEAK }

    private val carry = FloatArray(2)
    private var walkYaw: Float? = null
    private var sprint = false
    private var nextClick = 0L
    private var left = true
    private var airTicks = 0
    private var escape: Vec3? = null
    private var otherAim = false

    // titles arrive on the network thread
    @Volatile private var pausedUntil = 0L
    private var lastOrder: Order? = null
    private var lastOrderAt = 0L

    fun reset() {
        letGo()
        airTicks = 0
        escape = null
        pausedUntil = 0L
        lastOrder = null
    }

    fun letGo() {
        walkYaw = null
        carry.fill(0f)
    }

    fun sawTitle(text: String) {
        val order = orderIn(text.uppercase()) ?: return
        val now = System.currentTimeMillis()
        // the same title is sent again while its order still stands
        if (order == lastOrder && now - lastOrderAt < ORDER_REPEAT_MS) return
        lastOrder = order
        lastOrderAt = now
        pausedUntil = now + (impelPause() * 1000).toLong()
    }

    fun tick(self: LocalPlayer, sighting: SlayerBoss.Sighting?) {
        if (sighting == null || otherAim || inMania(sighting) || System.currentTimeMillis() < pausedUntil) return letGo()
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
        if (clotgoyles.isNotEmpty()) engage(self, clotgoyles, false)
        if (airTicks > slamLock() * 20) walkTo(self, escape ?: clearestWay(self).also { escape = it }, 0.5)
        else if (cadavers.isNotEmpty()) walkTo(self, pile(cadavers), 0.4)
        else walkYaw = null
    }

    /** The server sets you back if you walk by the camera while something else sends it another rotation, so the fight waits for that to end. */
    fun sentMotion(self: LocalPlayer) {
        otherAim = abs(RotationUtils.wrapDegrees(self.yRotLast - self.yRot)) > 0.01f || abs(self.xRotLast - self.xRot) > 0.01f
    }

    /** Swaps the pressed keys for ones that walk where the fight wants, relative to the camera. */
    fun steer(self: LocalPlayer, input: ClientInput) {
        val yaw = walkYaw ?: return
        val keys = input.keyPresses
        val (forward, strafe) = MoveFix.solve(yaw, self.yRot, 1.0, 0.0)
        val jump = keys.jump() || self.horizontalCollision && self.onGround()
        input.keyPresses = Input(forward > 0, forward < 0, strafe > 0, strafe < 0, jump, keys.shift(), sprint)
        input.moveVector = Vec2(strafe.toFloat(), forward.toFloat()).normalized()
    }

    private fun engage(self: LocalPlayer, targets: List<Entity>, bothButtons: Boolean) {
        val eye = self.eyePosition
        val target = targets.minBy { it.boundingBox.distanceToSqr(eye) }
        walkTo(self, target.position(), STAND_OFF)
        aimAt(self, target.boundingBox)
        val now = System.currentTimeMillis()
        val hit = (mc.hitResult as? EntityHitResult)?.entity
        if (now < nextClick || hit !in targets) return
        KeyMapping.click(if (left || !bothButtons) mc.options.keyAttack.key else mc.options.keyUse.key)
        left = !left
        nextClick = now + (1000 / cps() * (0.8 + Random.nextDouble() * 0.4)).toLong()
    }

    private fun walkTo(self: LocalPlayer, spot: Vec3, closeEnough: Double) {
        val distance = flat(self.position(), spot)
        walkYaw = if (distance > closeEnough) RotationUtils.look(self.position(), spot)[0] else null
        sprint = distance > SPRINT_FROM
    }

    private fun aimAt(self: LocalPlayer, box: AABB) {
        val eye = self.eyePosition
        val height = box.maxY - box.minY
        val want = RotationUtils.look(eye, Vec3(box.center.x, eye.y.coerceIn(box.minY + height * 0.35, box.minY + height * 0.75), box.center.z))
        val factor = min(1f, (aimSpeed() / 100).toFloat() * (0.85f + Random.nextFloat() * 0.3f))
        val toYaw = self.yRot + RotationUtils.wrapDegrees(want[0] - self.yRot) * factor
        val toPitch = self.xRot + (want[1] - self.xRot) * factor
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

    private fun bodyUnder(tag: Entity, boss: Entity): Entity? {
        val column = AABB(tag.x - 1, tag.y - 3.5, tag.z - 1, tag.x + 1, tag.y + 0.5, tag.z + 1)
        return tag.level().getEntities(tag, column) { it is LivingEntity && it !is ArmorStand && it !is LocalPlayer && it !== boss && it.isAlive }
            .minByOrNull { flat(it.position(), tag.position()) }
    }

    private fun isSpring(entity: Entity): Boolean {
        if (entity !is ArmorStand || entity.boundingBox.size <= 0.0) return false
        val textures = entity.getItemBySlot(EquipmentSlot.HEAD).get(DataComponents.PROFILE)?.partialProfile()?.properties()?.get("textures") ?: return false
        return NickLookups.skinHash(textures) == SPRING_SKIN
    }

    private fun inMania(boss: SlayerBoss.Sighting) = boss.status().any { "MANIA" in SlayerBoss.nametagText(it).orEmpty().uppercase() }

    private fun flat(a: Vec3, b: Vec3) = hypot(a.x - b.x, a.z - b.z)

    private fun orderIn(text: String) = when {
        "CLICK UP" in text -> Order.UP
        "CLICK DOWN" in text -> Order.DOWN
        JUMP.containsMatchIn(text) -> Order.JUMP
        SNEAK.containsMatchIn(text) -> Order.SNEAK
        else -> null
    }

    private companion object {
        // skull texture of the Killer Spring's candles
        const val SPRING_SKIN = "77f7a7bc8ac86f23ca7bf98afeb76960227e1832fe209a3026f6ceb8bde74f54"
        const val ORDER_REPEAT_MS = 2500L
        const val FIGHT_RANGE = 24.0
        const val SLAM_HEIGHT = 3.0
        const val PILE_RADIUS = 4.0
        const val ESCAPE = 7.0
        const val STAND_OFF = 2.2
        const val SPRINT_FROM = 3.0
        const val MAX_TURN = 30f
        val JUMP = Regex("\\bJUMP\\b")
        val SNEAK = Regex("\\bSNEAK\\b")
    }
}
