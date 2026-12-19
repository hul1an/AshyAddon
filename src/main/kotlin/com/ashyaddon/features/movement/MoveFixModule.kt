package com.ashyaddon.features.movement

import com.ashyaddon.Categories
import com.ashyaddon.events.TickStartEvent
import com.ashyaddon.utils.MoveFix
import com.ashyaddon.utils.RotationUtils
import com.ashyaddon.utils.SilentAim
import com.odtheking.odin.clickgui.settings.RenderableSetting.Companion.withDependency
import com.odtheking.odin.clickgui.settings.impl.NumberSetting
import com.odtheking.odin.clickgui.settings.impl.SelectorSetting
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Module
import net.minecraft.client.player.LocalPlayer
import net.minecraft.util.Mth
import kotlin.math.abs

object MoveFixModule : Module(
    name = "(A) Move Fix",
    category = Categories.MOVEMENT,
    description = "Walks diagonally for the free 2% of speed."
) {
    private enum class Mode(private val label: String) {
        STRAFE("45 Strafe"), FUNNY("Funny");
        override fun toString() = label
    }

    private val mode by SelectorSetting("Mode", Mode.STRAFE, desc = "45 Strafe walks diagonally for a little extra speed. Funny spins you round for everyone else while you still walk where you look.")
    private val offset by NumberSetting("Offset", 45.0, 15.0..45.0, 5.0, desc = "How far off your walking direction your body turns. 45 is the fastest.", unit = "°")
        .withDependency { mode == Mode.STRAFE }
    private val spinSpeed by NumberSetting("Spin Speed", 45.0, 5.0..120.0, 5.0, desc = "How far you turn each tick. 45 is a full turn every 8 ticks, 120 is three a second.", unit = "°")
        .withDependency { mode == Mode.FUNNY }

    private var side = 0f
    private val carry = FloatArray(2)
    private var lastTurn = -1000L
    private var ticks = 0L
    private var airborneAt = -1000L
    private var holding = false
    private var clickedAt = -1000L
    // a tick to let go, a tick for the click
    private const val CLICK_TICKS = 2L

    init {
        on<TickStartEvent> {
            ticks++
            val self = mc.player
            if (self == null || mc.level == null || ticks - clickedAt <= CLICK_TICKS) return@on drop()
            if (mode == Mode.FUNNY) spin(self) else strafe(self)
        }
    }

    private fun strafe(self: LocalPlayer) {
        if (refusal(self) != null) return drop()
        val options = mc.options
        val forward = MoveFix.impulse(options.keyUp.isDown, options.keyDown.isDown)
        val strafe = MoveFix.impulse(options.keyLeft.isDown, options.keyRight.isDown)
        val travel = Math.toDegrees(MoveFix.direction(self.yRot, forward.toDouble(), strafe.toDouble())).toFloat()
        val offset = offset.toFloat()
        if (side == 0f) {
            val from = RotationUtils.wireYaw(self)
            side = if (RotationUtils.angleBetween(from, 0f, travel + offset, 0f) <= RotationUtils.angleBetween(from, 0f, travel - offset, 0f)) 1f else -1f
        }
        var want = travel + offset * side
        val from = if (holding) SilentAim.yaw else RotationUtils.wireYaw(self)
        var turning = abs(Mth.wrapDegrees(want - from)) > 1f
        // one turn every two ticks at most
        if (turning && ticks - lastTurn < 2L) {
            if (!holding) return
            want = from
            turning = false
        }
        val step = RotationUtils.snapStep(from, self.xRot, RotationUtils.unwrap(want, from), self.xRot, 360f, 180f, carry)
        if (!SilentAim.setYielding(step[0], step[1], this)) return drop()
        if (turning) lastTurn = ticks
        hold()
    }

    private fun spin(self: LocalPlayer) {
        val options = mc.options
        val gameMode = mc.gameMode ?: return drop()
        if (options.keyAttack.isDown || options.keyUse.isDown || self.isUsingItem || gameMode.isDestroying || self.isPassenger || self.isFallFlying) return drop()
        val from = if (holding) SilentAim.yaw else RotationUtils.wireYaw(self)
        val step = RotationUtils.snapStep(from, self.xRot, from + spinSpeed.toFloat(), self.xRot, 360f, 180f, carry)
        if (!SilentAim.setYielding(step[0], step[1], this)) return drop()
        SilentAim.straightenWalk(this)
        if (options.keyJump.isDown && self.onGround()) SilentAim.holdSprintOff(this)
        hold()
    }

    private fun hold() {
        if (!holding) {
            carry[0] = 0f
            carry[1] = 0f
        }
        holding = true
    }

    private fun refusal(self: LocalPlayer): String? {
        val options = mc.options
        val gameMode = mc.gameMode ?: return "no game mode"
        return when {
            MoveFix.impulse(options.keyUp.isDown, options.keyDown.isDown) == 0f && MoveFix.impulse(options.keyLeft.isDown, options.keyRight.isDown) == 0f -> "not walking"
            options.keyShift.isDown || self.isCrouching -> "crouching"
            options.keyAttack.isDown || options.keyUse.isDown || self.isUsingItem || gameMode.isDestroying -> "clicking"
            self.isPassenger || self.abilities.flying || self.isFallFlying || self.isInWater || self.isInLava || self.onClimbable() || self.isSwimming -> "not on foot"
            !self.onGround() -> "airborne".also { airborneAt = ticks }
            ticks - airborneAt < 3L -> "mid-hop"
            options.keyJump.isDown -> "jumping"
            else -> null
        }
    }

    /** A click belongs to the camera's rotation, so the turn has to end first. True while it hasn't. */
    fun letGoForClick(): Boolean {
        if (holding) clickedAt = ticks
        return holding
    }

    private fun drop() {
        if (holding) SilentAim.release(this)
        holding = false
        side = 0f
        carry[0] = 0f
        carry[1] = 0f
    }

    override fun onDisable() {
        super.onDisable()
        drop()
    }
}
