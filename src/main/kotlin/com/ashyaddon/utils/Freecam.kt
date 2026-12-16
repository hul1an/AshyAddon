package com.ashyaddon.utils

import com.odtheking.odin.OdinMod.mc
import net.minecraft.client.KeyMapping
import net.minecraft.client.player.LocalPlayer
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** A camera flown on its own, moved every frame by the movement keys. */
object Freecam {
    // frames longer than this (a hitch) don't throw the camera
    private const val MAX_FRAME_TICKS = 4f

    @JvmStatic var active = false
        private set
    @JvmStatic var x = 0.0
        private set
    @JvmStatic var y = 0.0
        private set
    @JvmStatic var z = 0.0
        private set
    @JvmStatic var yaw = 0f
        private set
    @JvmStatic var pitch = 0f
        private set
    private var horizontalSpeed = 12.0
    private var verticalSpeed = 8.0

    @JvmStatic fun active() = active
    @JvmStatic fun x() = x
    @JvmStatic fun y() = y
    @JvmStatic fun z() = z
    @JvmStatic fun yaw() = yaw
    @JvmStatic fun pitch() = pitch

    fun start(player: LocalPlayer) {
        if (active) return
        x = player.x
        y = player.eyeY
        z = player.z
        yaw = player.yRot
        pitch = player.xRot
        active = true
    }

    fun stop() {
        active = false
    }

    fun setSpeed(horizontal: Double, vertical: Double) {
        horizontalSpeed = horizontal
        verticalSpeed = vertical
    }

    @JvmStatic
    fun turn(deltaYaw: Float, deltaPitch: Float) {
        yaw += deltaYaw
        pitch = (pitch + deltaPitch).coerceIn(-90f, 90f)
    }

    @JvmStatic
    fun advance(deltaTicks: Float) {
        if (mc.gui.screen() != null) return
        val options = mc.options
        val forward = axis(options.keyUp, options.keyDown)
        val right = axis(options.keyRight, options.keyLeft)
        val up = axis(options.keyJump, options.keyShift)
        if (forward == 0.0 && right == 0.0 && up == 0.0) return
        val seconds = minOf(deltaTicks, MAX_FRAME_TICKS) / 20.0
        var blocks = horizontalSpeed * seconds
        if (forward != 0.0 && right != 0.0) blocks *= sqrt(0.5)
        val radians = Math.toRadians(yaw.toDouble())
        val sin = sin(radians)
        val cos = cos(radians)
        x += blocks * (forward * -sin + right * -cos)
        z += blocks * (forward * cos + right * -sin)
        y += verticalSpeed * seconds * up
    }

    private fun axis(positive: KeyMapping, negative: KeyMapping): Double {
        val down = positive.isDown
        val up = negative.isDown
        return if (down == up) 0.0 else if (down) 1.0 else -1.0
    }
}
