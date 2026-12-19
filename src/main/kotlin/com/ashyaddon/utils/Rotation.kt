package com.ashyaddon.utils

import com.ashyaddon.features.render.ShowRotations
import com.odtheking.odin.OdinMod.mc
import net.minecraft.client.player.ClientInput
import net.minecraft.client.player.LocalPlayer
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState
import net.minecraft.util.Mth
import net.minecraft.world.entity.player.Input
import net.minecraft.core.BlockPos
import net.minecraft.world.level.ClipContext
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec2
import net.minecraft.world.phys.Vec3
import kotlin.math.*

/**
 * Server-side rotation that differs from the camera. One owner at a time; a yielding owner can be
 * taken over. The mixins on LocalPlayer send [yaw]/[pitch] and walk relative to them while [active].
 */
object SilentAim {
    var active = false
        private set
    var yaw = 0f
        private set
    var pitch = 0f
        private set
    private var owner: Any? = null
    private const val LET_GO_DEGREES = 5f
    private var yielding = false
    private var straightWalk = false
    private var sprintOff = false
    private var clicksFollow = false

    private var shownYaw = 0f
    private var shownPitch = 0f
    private var shownValid = false
    private var lastNanos = 0L

    fun set(newYaw: Float, newPitch: Float, claimant: Any): Boolean {
        if (active && owner !== claimant && !yielding) return false
        take(newYaw, newPitch, claimant, false)
        return true
    }

    fun setYielding(newYaw: Float, newPitch: Float, claimant: Any): Boolean {
        if (active && owner !== claimant) return false
        take(newYaw, newPitch, claimant, true)
        return true
    }

    private fun take(newYaw: Float, newPitch: Float, claimant: Any, yield: Boolean) {
        val self = mc.player
        yaw = if (self == null) newYaw else RotationUtils.mouseStep(self.yRotLast, newYaw)
        pitch = if (self == null) newPitch else RotationUtils.mouseStep(self.xRotLast, newPitch).coerceIn(-90f, 90f)
        active = true
        owner = claimant
        straightWalk = false
        sprintOff = false
        clicksFollow = false
        yielding = yield
    }

    fun giveWay(claimant: Any) {
        if (heldBy(claimant)) yielding = true
    }

    fun straightenWalk(claimant: Any) {
        if (heldBy(claimant)) straightWalk = true
    }

    fun straightWalk() = active && straightWalk

    fun holdSprintOff(claimant: Any) {
        if (heldBy(claimant)) sprintOff = true
    }

    fun sprintOff() = active && sprintOff

    /** The player's own item uses go along the held aim too, for aims meant to shoot with. */
    fun followClicks(claimant: Any) {
        if (heldBy(claimant)) clicksFollow = true
    }

    @JvmStatic
    fun useYaw(real: Float) = if (active && (clicksFollow || ClickGuard.acting)) yaw else real

    @JvmStatic
    fun usePitch(real: Float) = if (active && (clicksFollow || ClickGuard.acting)) pitch else real

    fun release(claimant: Any) {
        if (!heldBy(claimant)) return
        active = false
        owner = null
        straightWalk = false
        sprintOff = false
        clicksFollow = false
        yielding = false
        mc.player?.let { handBack(it) }
    }

    // full turns picked up while aiming stay on the camera, or the server sees a 360 in one tick
    private fun handBack(self: LocalPlayer) {
        val turns = ((self.yRotLast - self.yRot) / 360f).roundToInt() * 360f
        if (turns != 0f) {
            self.yRot += turns
            self.yRotO += turns
            self.yBob += turns
            self.yBobO += turns
        }
        if (RotationUtils.angleBetween(self.yRot, self.xRot, self.yRotLast, self.xRotLast) > LET_GO_DEGREES) ClickGuard.aimLetGo()
    }

    fun heldBy(claimant: Any) = active && owner === claimant

    fun holder(): String = when {
        !active -> "free"
        owner == null -> "unowned"
        else -> (owner as? Class<*>)?.simpleName ?: owner!!::class.java.simpleName
    }

    fun sentYaw(self: LocalPlayer) = if (active) yaw else self.yRot
    fun sentPitch(self: LocalPlayer) = if (active) pitch else self.xRot
    fun sentEye(self: LocalPlayer) = Vec3(self.xLast, self.yLast + self.eyeHeight, self.zLast)

    /** For callers that send their own rotation packet, so the next movement packet doesn't snap back. */
    fun told(self: LocalPlayer, newYaw: Float, newPitch: Float) {
        self.yRotLast = newYaw
        self.xRotLast = newPitch
    }

    @JvmStatic
    fun sendYaw(self: LocalPlayer, real: Float) = if (active) yaw else real

    @JvmStatic
    fun sendPitch(self: LocalPlayer, real: Float) = if (active) pitch else real

    @JvmStatic
    fun moveYaw(real: Float) = if (active) yaw else real

    /** Third person model follows the sent rotation when Show Rotations is on. */
    @JvmStatic
    fun shape(state: LivingEntityRenderState, realYaw: Float, realPitch: Float) {
        if (!ShowRotations.enabled) {
            shownValid = false
            lastNanos = 0L
            return
        }
        val now = System.nanoTime()
        val elapsed = min(if (lastNanos == 0L) 0f else ((now - lastNanos) / 1.0E9).toFloat(), 0.25f)
        lastNanos = now
        val wantYaw = if (active) yaw else realYaw
        val wantPitch = if (active) pitch else realPitch
        if (!shownValid) {
            shownYaw = wantYaw
            shownPitch = wantPitch
            shownValid = true
        } else {
            val factor = 1f - exp(-24f * elapsed)
            shownYaw += Mth.wrapDegrees(wantYaw - shownYaw) * factor
            shownPitch += (wantPitch - shownPitch) * factor
        }
        if (!active && abs(Mth.wrapDegrees(shownYaw - realYaw)) < 0.05f && abs(shownPitch - realPitch) < 0.05f) return
        var lag = Mth.wrapDegrees(shownYaw - state.bodyRot)
        // vanilla keeps the head within 50 degrees of the body
        if (abs(lag) > 50f) {
            val limit = 50f * sign(lag)
            state.bodyRot = Mth.wrapDegrees(shownYaw - limit)
            lag = limit
        }
        state.yRot = lag
        state.xRot = shownPitch
    }
}

object RotationUtils {
    /** Smallest rotation step the mouse can produce at the current sensitivity. */
    fun gcd(): Float {
        val step = mc.options.sensitivity().get() * 0.6 + 0.2
        return (step * step * step * 1.2).toFloat()
    }

    /** [to], moved to the nearest rotation a whole number of mouse counts away from [from]. */
    fun mouseStep(from: Float, to: Float): Float {
        val gcd = gcd()
        return from + ((to - from) / gcd).roundToInt() * gcd
    }

    /** Where the rotation the server last got meets [box] within [reach], or null if it misses or a block is in the way. */
    fun sentHit(self: LocalPlayer, box: AABB, reach: Double): Vec3? {
        val eye = SilentAim.sentEye(self)
        val at = if (box.contains(eye)) eye else box.clip(eye, eye.add(dir(self.yRotLast, self.xRotLast).scale(reach))).orElse(null) ?: return null
        return at.takeIf { clip(self, eye, at).type == HitResult.Type.MISS }
    }

    /** The block face under the rotation the server last got, if that block is [pos]. */
    fun sentBlockHit(self: LocalPlayer, pos: BlockPos, reach: Double): BlockHitResult? {
        val eye = SilentAim.sentEye(self)
        return clip(self, eye, eye.add(dir(self.yRotLast, self.xRotLast).scale(reach))).takeIf { it.type == HitResult.Type.BLOCK && it.blockPos == pos }
    }

    fun clip(self: LocalPlayer, from: Vec3, to: Vec3): BlockHitResult =
        self.level().clip(ClipContext(from, to, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, self))

    /** The middle of [box] if looking there reaches it, else its nearest point a little inside the edge. */
    fun aimPoint(eye: Vec3, box: AABB, reach: Double): Vec3 {
        val centre = box.center
        val end = eye.add(centre.subtract(eye).normalize().scale(reach))
        return if (box.contains(eye) || box.clip(eye, end).isPresent) centre else closestPoint(box.deflate(min(0.1, box.size / 4)), eye)
    }

    fun wrapDegrees(angle: Float): Float {
        var a = angle % 360f
        if (a >= 180f) a -= 360f
        if (a < -180f) a += 360f
        return a
    }

    fun look(eye: Vec3, target: Vec3): FloatArray {
        val dx = target.x - eye.x
        val dy = target.y - eye.y
        val dz = target.z - eye.z
        val flat = sqrt(dx * dx + dz * dz)
        return floatArrayOf((Math.toDegrees(atan2(dz, dx)) - 90.0).toFloat(), (-Math.toDegrees(atan2(dy, flat))).toFloat())
    }

    fun angleBetween(yaw1: Float, pitch1: Float, yaw2: Float, pitch2: Float): Float {
        val dyaw = wrapDegrees(yaw1 - yaw2)
        val dpitch = pitch1 - pitch2
        return sqrt(dyaw * dyaw + dpitch * dpitch)
    }

    fun dir(yaw: Float, pitch: Float): Vec3 {
        val y = Math.toRadians(yaw.toDouble())
        val p = Math.toRadians(pitch.toDouble())
        return Vec3(-sin(y) * cos(p), -sin(p), cos(y) * cos(p))
    }

    fun closestPoint(box: AABB, from: Vec3) = Vec3(
        from.x.coerceIn(box.minX, box.maxX), from.y.coerceIn(box.minY, box.maxY), from.z.coerceIn(box.minZ, box.maxZ)
    )

    fun stepToBox(eye: Vec3, box: AABB, yaw: Float, pitch: Float, maxYaw: Float, maxPitch: Float, smooth: Float): FloatArray {
        val centre = box.center
        val tx = centre.x - eye.x
        val ty = centre.y - eye.y
        val tz = centre.z - eye.z
        val flat = sqrt(tx * tx + tz * tz)
        val dyaw = wrapDegrees((Math.toDegrees(atan2(tz, tx)) - 90.0).toFloat() - yaw)
        val dpitch = (-Math.toDegrees(atan2(ty, flat))).toFloat() - pitch
        val stepYaw = if (abs(dyaw) <= 1f) 0f else smoothAngle(dyaw.coerceIn(-maxYaw, maxYaw), smooth)
        val stepPitch = if (abs(dpitch) <= 1f) 0f else smoothAngle(dpitch.coerceIn(-maxPitch, maxPitch), smooth)
        return floatArrayOf(yaw + stepYaw, wrapDegrees(pitch + stepPitch))
    }

    /** Steps toward a rotation in whole mouse increments; [carry] keeps the rounding remainder between calls. */
    fun snapStep(fromYaw: Float, fromPitch: Float, toYaw: Float, toPitch: Float, maxYaw: Float, maxPitch: Float, carry: FloatArray): FloatArray {
        var dyaw = wrapDegrees(toYaw - fromYaw).coerceIn(-maxYaw, maxYaw)
        var dpitch = (toPitch - fromPitch).coerceIn(-maxPitch, maxPitch)
        val gcd = gcd()
        if (gcd > 0f) {
            val wantYaw = dyaw + carry[0]
            val wantPitch = dpitch + carry[1]
            dyaw = (wantYaw / gcd).roundToInt() * gcd
            dpitch = (wantPitch / gcd).roundToInt() * gcd
            carry[0] = wantYaw - dyaw
            carry[1] = wantPitch - dpitch
        }
        return floatArrayOf(fromYaw + dyaw, (fromPitch + dpitch).coerceIn(-90f, 90f))
    }

    fun wireYaw(player: LocalPlayer) = player.yRotLast

    fun unwrap(target: Float, from: Float) = from + wrapDegrees(target - from)

    fun continuous(player: LocalPlayer, yaw: Float) = unwrap(yaw, wireYaw(player))

    fun face(player: LocalPlayer, yaw: Float, pitch: Float) {
        player.yRot = continuous(player, yaw)
        player.xRot = pitch.coerceIn(-90f, 90f)
    }

    fun faceYaw(player: LocalPlayer, yaw: Float) {
        player.yRot = continuous(player, yaw)
    }

    private fun smoothAngle(angle: Float, smooth: Float) = angle * (1f - smooth.coerceIn(0f, 1f))
}

object MoveFix {
    private val debt = DoubleArray(1)

    fun direction(yawDegrees: Float, forward: Double, strafe: Double): Double {
        var yaw = yawDegrees
        if (forward < 0.0) yaw += 180f
        val factor = when {
            forward < 0.0 -> -0.5f
            forward > 0.0 -> 0.5f
            else -> 1f
        }
        if (strafe > 0.0) yaw -= 90f * factor
        else if (strafe < 0.0) yaw += 90f * factor
        return Math.toRadians(yaw.toDouble())
    }

    fun solve(realYaw: Float, serverYaw: Float, forward: Double, strafe: Double, forwardOnly: Boolean = false): IntArray {
        val intended = direction(realYaw, forward, strafe)
        var bestForward = if (forwardOnly) 1 else 0
        var bestStrafe = 0
        var best = Double.MAX_VALUE
        for (f in (if (forwardOnly) 1 else -1)..1) for (s in -1..1) {
            if (f == 0 && s == 0) continue
            val difference = abs(Mth.wrapDegrees(Math.toDegrees(intended - direction(serverYaw, f.toDouble(), s.toDouble()))))
            if (difference < best) {
                best = difference
                bestForward = f
                bestStrafe = s
            }
        }
        return intArrayOf(bestForward, bestStrafe)
    }

    /** Like [solve] but trades sideways error over ticks so the walk averages out straight. */
    fun straight(realYaw: Float, serverYaw: Float, forward: Double, strafe: Double, debt: DoubleArray): IntArray {
        val intended = Math.toDegrees(direction(realYaw, forward, strafe))
        val keepForward = forward > 0.0 && abs(Mth.wrapDegrees(intended - serverYaw)) <= 45.0
        var bestForward = 0
        var bestStrafe = 0
        var bestError = 0.0
        var best = Double.MAX_VALUE
        for (f in (if (keepForward) 1 else -1)..1) for (s in -1..1) {
            if (f == 0 && s == 0) continue
            val error = Mth.wrapDegrees(intended - Math.toDegrees(direction(serverYaw, f.toDouble(), s.toDouble())))
            val radians = Math.toRadians(error)
            val score = abs(debt[0] + sin(radians)) + (1.0 - cos(radians))
            if (score < best) {
                best = score
                bestForward = f
                bestStrafe = s
                bestError = error
            }
        }
        debt[0] = (debt[0] + sin(Math.toRadians(bestError))).coerceIn(-1.0, 1.0)
        return intArrayOf(bestForward, bestStrafe)
    }

    fun impulse(positive: Boolean, negative: Boolean) = if (positive == negative) 0f else if (positive) 1f else -1f

    /** Called after the keyboard input ticks: re-picks the keys so walking relative to the sent yaw goes where the camera meant. */
    @JvmStatic
    fun apply(input: ClientInput) {
        val player = mc.player ?: return
        if (!SilentAim.active) return
        val keys = input.keyPresses
        val forward = impulse(keys.forward(), keys.backward()).toDouble()
        val strafe = impulse(keys.left(), keys.right()).toDouble()
        val sprint = keys.sprint() && !SilentAim.sprintOff()
        if (forward == 0.0 && strafe == 0.0) {
            if (sprint != keys.sprint()) input.keyPresses = Input(false, false, false, false, keys.jump(), keys.shift(), sprint)
            return
        }
        val real = player.yRot
        val solved = if (SilentAim.straightWalk()) straight(real, SilentAim.yaw, forward, strafe, debt)
        else solve(real, SilentAim.yaw, forward, strafe)
        input.keyPresses = Input(solved[0] > 0, solved[0] < 0, solved[1] > 0, solved[1] < 0, keys.jump(), keys.shift(), sprint)
        input.moveVector = Vec2(solved[1].toFloat(), solved[0].toFloat()).normalized()
        if (!sprint) player.isSprinting = false
    }
}
