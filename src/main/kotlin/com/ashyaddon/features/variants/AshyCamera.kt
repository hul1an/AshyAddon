package com.ashyaddon.features.variants

import com.ashyaddon.events.TickStartEvent
import com.ashyaddon.utils.Freecam
import com.ashyaddon.utils.Freelook
import com.odtheking.odin.clickgui.settings.RenderableSetting.Companion.withDependency
import com.odtheking.odin.clickgui.settings.impl.BooleanSetting
import com.odtheking.odin.clickgui.settings.impl.NumberSetting
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Category
import com.odtheking.odin.features.Module
import net.minecraft.client.CameraType
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.round

object AshyCamera : Module(
    name = "(A) Camera",
    category = Category.RENDER,
    description = "Custom third person distance, zoom out animation, no front view and clipping through blocks."
) {
    private var distance by NumberSetting("Distance", 4.0, 0.5..16.0, 0.5, desc = "How far back the third-person camera sits. Normal is four blocks.", unit = "b")
    private val scrollDistance by BooleanSetting("Scroll Distance", false, desc = "In third person, the scroll wheel moves the camera nearer or further instead of changing your hotbar slot.")
    private val smooth by BooleanSetting("Smooth Camera", false, desc = "Smoothly slides the camera out to third person.")
    private val amount by NumberSetting("Smooth Amount", 50.0, 1.0..95.0, 1.0, desc = "How long that slide takes. More is slower.", unit = "%").withDependency { smooth }
    private val clip by BooleanSetting("Clip Through Blocks", false, desc = "Lets the camera go through walls.")
    private val noFront by BooleanSetting("No Front View", false, desc = "Skips the front view that looks at your own face when you press F5.")

    private const val VANILLA_DISTANCE = 4.0
    private const val ZOOM_RATE = 14.0
    private const val DISTANCE_STEP = 0.5
    private var zoomShown = Double.NaN
    private var zoomNanos = 0L
    private var shown = 0f
    private var started = false
    private var easeNanos = 0L

    init {
        on<TickStartEvent> {
            if (mc.options.cameraType.isFirstPerson && !Freelook.active) started = false
            if (noFront && mc.options.cameraType == CameraType.THIRD_PERSON_FRONT) mc.options.cameraType = CameraType.FIRST_PERSON
        }
    }

    override fun onDisable() {
        started = false
        easeNanos = 0L
        zoomShown = Double.NaN
        super.onDisable()
    }

    fun baseDistance(): Double = if (enabled) distance else VANILLA_DISTANCE

    /** The distance the camera wants before walls cut it short; [wanted] is vanilla's. */
    @JvmStatic
    fun zoom(wanted: Float): Float {
        if (Freelook.active) return ease(Freelook.distance().toFloat())
        if (!enabled) return wanted
        val now = System.nanoTime()
        if (zoomShown.isNaN()) zoomShown = distance
        else {
            val elapsed = minOf((now - zoomNanos) / 1.0E9, 0.25)
            zoomShown += (distance - zoomShown) * (1.0 - exp(-ZOOM_RATE * elapsed))
            if (abs(distance - zoomShown) < 0.001) zoomShown = distance
        }
        zoomNanos = now
        return ease(zoomShown.toFloat())
    }

    /** Slides out towards [target] after a switch to third person; coming in is instant. */
    private fun ease(target: Float): Float {
        if (!enabled || !smooth) return target
        val now = System.nanoTime()
        val elapsed = if (easeNanos == 0L) 0f else minOf((now - easeNanos) / 1.0E9f, 0.25f)
        easeNanos = now
        if (!started) {
            started = true
            shown = 0f
        }
        if (target <= shown) shown = target
        else {
            val rate = (1.0 - amount / 100.0) * 20.0 + 0.5
            shown += (target - shown) * (1f - exp(-rate * elapsed).toFloat())
            if (abs(target - shown) < 0.001f) shown = target
        }
        return shown
    }

    @JvmStatic
    fun clips() = enabled && clip

    /** Turns the scroll wheel into camera distance; true when it was used. */
    @JvmStatic
    fun scroll(notches: Double): Boolean {
        if (Freelook.zoom(notches)) return true
        if (!enabled || !scrollDistance || notches == 0.0 || mc.options.cameraType.isFirstPerson || Freecam.active) return false
        distance = (round((distance - notches * DISTANCE_STEP) / DISTANCE_STEP) * DISTANCE_STEP).coerceIn(0.5, 16.0)
        return true
    }
}
