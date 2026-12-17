package com.ashyaddon.utils

import com.ashyaddon.features.variants.AshyCamera
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow

/** An orbiting third-person camera that the mouse turns instead of the player. */
object Freelook {
    private const val NEAREST = 0.5
    private const val FURTHEST = 16.0
    private const val ZOOM_STEP = 0.85
    private const val ZOOM_RATE = 14.0

    @JvmStatic var active = false
        private set
    @JvmStatic var yaw = 0f
        private set
    @JvmStatic var pitch = 0f
        private set
    private var target = 4.0
    private var shown = 4.0
    private var lastNanos = 0L

    @JvmStatic fun active() = active
    @JvmStatic fun yaw() = yaw
    @JvmStatic fun pitch() = pitch

    fun start(initialYaw: Float, initialPitch: Float) {
        if (active) return
        yaw = initialYaw
        pitch = initialPitch
        target = AshyCamera.baseDistance()
        shown = target
        lastNanos = 0L
        active = true
    }

    fun stop() {
        active = false
    }

    @JvmStatic
    fun turn(deltaYaw: Float, deltaPitch: Float) {
        yaw += deltaYaw
        pitch = (pitch + deltaPitch).coerceIn(-90f, 90f)
    }

    fun zoom(notches: Double): Boolean {
        if (!active || notches == 0.0) return false
        target = (target * ZOOM_STEP.pow(notches)).coerceIn(NEAREST, FURTHEST)
        return true
    }

    fun distance(): Double {
        val now = System.nanoTime()
        val elapsed = if (lastNanos == 0L) 0.0 else minOf((now - lastNanos) / 1.0E9, 0.25)
        lastNanos = now
        shown += (target - shown) * (1.0 - exp(-ZOOM_RATE * elapsed))
        if (abs(target - shown) < 0.001) shown = target
        return shown
    }
}
