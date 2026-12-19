package com.ashyaddon.features.movement

import com.ashyaddon.Categories
import com.ashyaddon.events.TickStartEvent
import com.mojang.blaze3d.platform.InputConstants
import com.odtheking.odin.clickgui.settings.RenderableSetting.Companion.withDependency
import com.odtheking.odin.clickgui.settings.impl.BooleanSetting
import com.odtheking.odin.clickgui.settings.impl.KeybindSetting
import com.odtheking.odin.clickgui.settings.impl.KeybindSetting.Companion.isDown
import com.odtheking.odin.clickgui.settings.impl.NumberSetting
import com.odtheking.odin.events.TickEvent
import com.odtheking.odin.events.core.on
import com.odtheking.odin.events.core.onReceive
import com.odtheking.odin.features.Module
import com.odtheking.odin.utils.render.roundedRect
import com.odtheking.odin.utils.render.text
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Scales the client tick clock. Precharge runs it slow to bank real time against the 50 ms a tick
 * should take, then spends the bank running fast; the server sees the average stay near 20 TPS.
 */
object Timer : Module(
    name = "(A) Timer",
    category = Categories.MOVEMENT,
    description = "Speeds up or slows down your game (can be used on the P3 ring). The server can count the extra movement, so this is a ban risk."
) {
    private val multiplier by NumberSetting("Multiplier", 5.0, 0.1..10.0, 0.1, desc = "How fast the game clock runs. Above one is faster, below one is slower.", unit = "x")
    private val actionsOnly by BooleanSetting("Actions Only", false, desc = "Only speeds the clock up while you are standing still.")
    private val precharge by BooleanSetting("Precharge", false, desc = "Runs the clock slow to build up credit, then spends it in a burst on the fire key.")
    private val chargeRate by NumberSetting("Charge Rate", 0.1, 0.01..0.95, 0.01, desc = "How slowly the clock runs while it is building up credit.", unit = "x").withDependency { precharge }
    private val maxCharge by NumberSetting("Max Charge", 150.0, 100.0..5000.0, 50.0, desc = "The most credit that can be built up.", unit = "ms").withDependency { precharge }
    private val chargeLimit by NumberSetting("Charge Limit", 100.0, 1.0..100.0, 1.0, desc = "How full the credit bar is allowed to get, as a share of Max Charge.", unit = "%").withDependency { precharge }
    private val chargeKey by KeybindSetting("Charge Key", InputConstants.UNKNOWN, desc = "Hold to build up credit.").withDependency { precharge }
    private val fireKey by KeybindSetting("Fire Key", InputConstants.UNKNOWN, desc = "Spends the credit in one burst.").withDependency { precharge }
    private val autoThrottle by BooleanSetting("Auto-Throttle Fire", false, desc = "Paces the burst on its own instead of spending it all at once.").withDependency { precharge }
    private val fireBurst by NumberSetting("Fire Burst", 150.0, 40.0..1000.0, 10.0, desc = "How long one burst lasts.", unit = "ms").withDependency { precharge && autoThrottle }
    private val fireCooldown by NumberSetting("Fire Cooldown", 850.0, 50.0..3000.0, 10.0, desc = "How long to wait between bursts.", unit = "ms").withDependency { precharge && autoThrottle }

    private const val TICK_MS = 50.0
    private var chargeMs = 0.0
    private var lastMs = 0L
    private var effective = 1f
    private var firePhaseMs = 0L
    private var fireCooling = false
    private var wasFiring = false

    private var setbacks = 0
    private var recentSetbacks = 0.0
    private var lastSetbackSample = 0L
    private var newSetbacks = 0

    private val hud by HUD("Timer HUD", "Shows the charge bar and server corrections while Precharge is on.", example = {
        drawPanel(0.5f, "Charge 50%")
        118 to 26
    }) {
        if (!precharge || !enabled) return@HUD
        val frac = (chargeMs / maxOf(1.0, maxCharge)).coerceIn(0.0, 1.0).toFloat()
        drawPanel(frac, "Charge ${(frac * 100).roundToInt()}%")
    }

    private fun net.minecraft.client.gui.GuiGraphicsExtractor.drawPanel(frac: Float, top: String) {
        val corrected = recentSetbacks > 0.5
        roundedRect(0, 0, 118, 26, if (corrected) 0xC0303030.toInt() else 0xB0101010.toInt(), 4f)
        roundedRect(2, 2, 116, 12, 0xFF090909.toInt(), 3f)
        val fill = when {
            charging() -> 0xFF4FC3F7.toInt()
            firing() && chargeMs > 0.5 -> 0xFFFF7043.toInt()
            else -> 0xFF66BB6A.toInt()
        }
        if (frac > 0.001f) roundedRect(3, 3, 3 + (113 * frac).toInt(), 11, fill, 2.5f)
        text(top, 4, 3)
        text("Corrections $setbacks${if (corrected) "  ●" else ""}", 4, 15)
    }

    init {
        onReceive<ClientboundPlayerPositionPacket> { newSetbacks++ }

        on<TickStartEvent> {
            val now = System.currentTimeMillis()
            val dt = if (lastSetbackSample == 0L) 0.05 else minOf(1.0, (now - lastSetbackSample) / 1000.0)
            lastSetbackSample = now
            setbacks += newSetbacks
            recentSetbacks = recentSetbacks * 0.2.pow(dt) + newSetbacks
            newSetbacks = 0
        }

        on<TickEvent.End> { tick(System.currentTimeMillis()) }
    }

    private fun charging() = chargeKey.isDown()
    private fun firing() = fireKey.isDown()

    private fun movingInput(): Boolean {
        val o = mc.options
        return o.keyUp.isDown || o.keyDown.isDown || o.keyLeft.isDown || o.keyRight.isDown || o.keyJump.isDown
    }

    /** Read by the delta tracker mixin every frame. */
    @JvmStatic
    fun multiplier(): Float = when {
        !enabled -> 1f
        actionsOnly -> if (movingInput()) 1f else multiplier.toFloat()
        precharge -> effective
        else -> multiplier.toFloat()
    }

    private fun tick(now: Long) {
        if (!precharge) {
            lastMs = 0L
            effective = 1f
            wasFiring = false
            return
        }
        val ceiling = maxCharge * chargeLimit / 100.0
        val charging = charging()
        val firing = firing() && chargeMs > 0.5
        if (lastMs == 0L) lastMs = now
        val realDelta = (now - lastMs).toDouble()
        lastMs = now
        if (charging) {
            chargeMs += realDelta - TICK_MS
            effective = chargeRate.toFloat()
        } else if (firing) {
            var fast = true
            if (autoThrottle) {
                if (!wasFiring) {
                    firePhaseMs = now
                    fireCooling = false
                }
                if (fireCooling) {
                    if (now - firePhaseMs >= fireCooldown) {
                        fireCooling = false
                        firePhaseMs = now
                    } else fast = false
                } else if (now - firePhaseMs >= fireBurst) {
                    fireCooling = true
                    firePhaseMs = now
                    fast = false
                }
            }
            if (fast) {
                chargeMs -= TICK_MS - realDelta
                effective = multiplier.toFloat()
            } else effective = 1f
        } else effective = 1f
        wasFiring = firing
        chargeMs = chargeMs.coerceIn(0.0, ceiling)
    }

    override fun onEnable() {
        super.onEnable()
        chargeMs = 0.0
        lastMs = 0L
        effective = 1f
        wasFiring = false
        fireCooling = false
        setbacks = 0
        recentSetbacks = 0.0
        lastSetbackSample = 0L
    }
}
