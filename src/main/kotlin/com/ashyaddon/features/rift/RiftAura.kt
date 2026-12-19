package com.ashyaddon.features.rift

import com.ashyaddon.utils.ItemTags
import com.ashyaddon.utils.RotationUtils
import com.ashyaddon.utils.SilentAim
import com.odtheking.odin.OdinMod.mc
import com.odtheking.odin.utils.skyblock.Island
import com.odtheking.odin.utils.skyblock.LocationUtils
import kotlin.math.roundToInt
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.Entity
import net.minecraft.world.item.component.SwingAnimation
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.EntityHitResult
import net.minecraft.world.phys.Vec3

/** Holding [itemId] in the Rift: eases the server-side aim onto the nearest target and keeps using the item on it. */
abstract class RiftAura(private val itemId: String) {
    private var cooldown = 0
    private var aiming = false
    private var yawRemainder = 0f
    private var pitchRemainder = 0f
    private val locked = ArrayList<Entity>()
    var held = false
        private set

    abstract fun isTarget(entity: Entity): Boolean

    open fun group(seed: Entity): List<Entity> = listOf(seed)

    fun tick() {
        if (cooldown > 0) cooldown--
        val self = mc.player
        held = self != null && LocationUtils.isCurrentArea(Island.Rift) && ItemTags.skyblockId(self.mainHandItem) == itemId
        val gameMode = mc.gameMode
        if (self == null || mc.level == null || gameMode == null || mc.gui.screen() != null || !held) return standDown()
        val eye = SilentAim.sentEye(self)
        val reach = self.entityInteractionRange()
        val target = target(eye, reach + TURN_MARGIN) ?: return standDown()
        val wireYaw = self.yRotLast
        val wirePitch = self.xRotLast
        val box = target.boundingBox
        val hit = if (box.contains(eye)) java.util.Optional.of(eye) else box.clip(eye, eye.add(RotationUtils.dir(wireYaw, wirePitch).scale(reach)))
        if (!turn(eye, box, wireYaw, wirePitch)) return standDown()
        if (hit.isPresent && cooldown == 0) {
            val result = gameMode.interact(self, target, EntityHitResult(target, hit.get()), InteractionHand.MAIN_HAND)
            if (result is InteractionResult.Success && result.swingSource() == InteractionResult.SwingSource.PREDICTED) self.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT, false)
            cooldown = RIGHT_CLICK_DELAY
        }
    }

    private fun target(eye: Vec3, range: Double): Entity? {
        locked.removeIf { it.isRemoved || !it.isAlive || !isTarget(it) }
        nearest(locked, eye, range)?.let { return it }
        locked.clear()
        val around = mc.level?.getEntities(null as Entity?, AABB(eye, eye).inflate(range)) { isTarget(it) } ?: return null
        val seed = nearest(around, eye, range) ?: return null
        locked.addAll(group(seed))
        return seed
    }

    private fun nearest(entities: List<Entity>, eye: Vec3, range: Double): Entity? =
        entities.filter { it.boundingBox.distanceToSqr(eye) < range * range }.minByOrNull { it.boundingBox.distanceToSqr(eye) }

    private fun turn(eye: Vec3, box: AABB, fromYaw: Float, fromPitch: Float): Boolean {
        val want = RotationUtils.look(eye, box.center)
        val factor = SPEED * (0.85f + Math.random().toFloat() * 0.3f)
        var yawDelta = (RotationUtils.wrapDegrees(want[0] - fromYaw) * factor).coerceIn(-MAX_TURN, MAX_TURN)
        var pitchDelta = ((want[1] - fromPitch) * factor).coerceIn(-18f, 18f)
        val gcd = RotationUtils.gcd()
        if (gcd > 0f) {
            val yawSum = yawDelta + yawRemainder
            val pitchSum = pitchDelta + pitchRemainder
            yawDelta = (yawSum / gcd).roundToInt() * gcd
            pitchDelta = (pitchSum / gcd).roundToInt() * gcd
            yawRemainder = yawSum - yawDelta
            pitchRemainder = pitchSum - pitchDelta
        }
        aiming = SilentAim.set(fromYaw + yawDelta, (fromPitch + pitchDelta).coerceIn(-90f, 90f), this, true)
        return aiming
    }

    fun release() = locked.clear()

    fun locked(): List<Entity> = locked

    fun standDown() {
        if (aiming) {
            SilentAim.release(this)
            aiming = false
        }
        yawRemainder = 0f
        pitchRemainder = 0f
        locked.clear()
    }

    private companion object {
        const val RIGHT_CLICK_DELAY = 4
        // turn toward targets a little past reach so the hit lands the moment it's in range
        const val TURN_MARGIN = 1.5
        const val SPEED = 0.4f
        const val MAX_TURN = 30f
    }
}
