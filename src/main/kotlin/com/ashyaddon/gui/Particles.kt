package com.ashyaddon.gui

import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/** The specks drifting down behind the menu, shaped by the theme. */
class Particles {

    enum class Style(val fall: Float = 1f, val sway: Float = 4f) {
        FRAGMENT, FLAKE(0.72f, 14f), SPARK, SHARD, MOTE(0.55f, 8f), SPORE(0.78f, 11f), CINDER, STREAK(0.8f, 9f), PIXEL(sway = 1.5f), BLOOD
    }

    private class Speck(random: Random) {
        val left = random.nextFloat()
        val size = 1.2f + random.nextFloat() * 3f
        val opacity = 0.1f + random.nextFloat() * 0.26f
        val duration = 9f + random.nextFloat() * 9f
        val drift = -46f + random.nextFloat() * 92f
        val spin = -4f + random.nextFloat() * 8f
        val phase = random.nextFloat() * 2f * PI.toFloat()
        val depth = 0.55f + random.nextFloat() * 0.45f
        val soft = random.nextFloat() > 0.78f
        var progress = random.nextFloat()
    }

    private val specks = Random(20260903).let { random -> List(32) { Speck(random) } }
    private var clock = 0f

    fun advance(seconds: Float, style: Style, still: Boolean) {
        clock += seconds
        if (still) return
        for (speck in specks) {
            val at = speck.progress + seconds * style.fall / speck.duration
            speck.progress = at - floor(at)
        }
    }

    fun render(style: Style, x: Float, y: Float, width: Float, height: Float, unit: Float, fade: Float) {
        val top = y - height * 0.06f - 20f * unit
        val count = (18f * width * height / (1920f * 1080f * unit * unit)).roundToInt().coerceIn(6, specks.size)
        for (speck in specks.take(count)) {
            val at = speck.progress
            val centreX = x + speck.left * width + (at * speck.drift + sin(clock * 0.4f + speck.phase) * style.sway) * unit
            val centreY = top + at * (height * 1.18f + 20f * unit)
            draw(style, speck, centreX, centreY, speck.size * speck.depth * unit, speck.opacity * fade)
        }
    }

    private fun draw(style: Style, speck: Speck, x: Float, y: Float, scale: Float, alpha: Float) {
        val spin = speck.progress * speck.spin
        when (style) {
            Style.FRAGMENT -> Draw.moved(x, y, spin) { Draw.rect(-scale * 0.43f, -scale * 0.25f, scale * 0.86f, scale * 0.5f, argb(alpha, 0xC3C5C6)) }
            Style.FLAKE -> {
                val arm = scale * 1.15f
                val thickness = (scale * 0.16f).coerceAtLeast(0.6f)
                for (spoke in 0 until 3) Draw.moved(x, y, spin * 0.35f + spoke * PI.toFloat() / 3f) {
                    Draw.rect(-arm, -thickness / 2, arm * 2, thickness, argb(alpha, 0xDFF3FF))
                }
                if (speck.soft) Draw.circle(x, y, arm * 0.9f, argb(alpha * 0.3f, 0xADDCF1))
            }
            Style.SHARD -> {
                val side = scale * 0.8f
                Draw.circle(x, y, scale * 1.18f, argb(alpha * 0.22f, 0xA685D7))
                Draw.moved(x, y, spin * 0.7f) { Draw.rect(-side * 0.4f, -side / 2, side * 0.8f, side, argb(alpha, 0xB69BDF)) }
            }
            Style.MOTE -> mote(x, y, scale * 0.85f, alpha * 0.55f, 0x8990A4, 0x707891, 2.2f)
            Style.SPORE -> mote(x, y, scale, alpha, 0x8AC99E, 0x5AB477, if (speck.soft) 2.6f else 0f)
            Style.STREAK -> {
                val w = (scale * 1.7f).coerceAtLeast(1.6f)
                val h = (scale * 0.42f).coerceAtLeast(0.7f)
                Draw.circle(x, y, w * 0.55f, argb(alpha * 0.24f, 0x63CAC3))
                Draw.round(x - w / 2, y - h / 2, w, h, h / 2, argb(alpha, 0x83D6D0))
            }
            Style.PIXEL -> {
                val side = (scale * 0.85f).coerceAtLeast(1f)
                if (speck.soft) Draw.rect(x - side, y - side, side * 2, side * 2, argb(alpha * 0.22f, 0x2E8FA6))
                Draw.rect(x - side / 2, y - side / 2, side, side, argb(alpha, 0x6FE0F2))
            }
            Style.SPARK -> spark(x, y, scale, alpha * flicker(speck, 0.75f, 0.55f, 2.6f), 0xFFE0A1, 0xED7D32, 0xF46625, 2.6f)
            Style.CINDER -> spark(x, y, scale * 0.85f, alpha * flicker(speck, 0.8f, 0.3f, 1.7f), 0xFFD0BD, 0xD95866, 0xCD4153, 3.4f)
            Style.BLOOD -> spark(x, y, scale, alpha * flicker(speck, 0.78f, 0.45f, 3.1f), 0xFFC9A6, 0xE4553A, 0xB4291A, 3f)
        }
    }

    private fun flicker(speck: Speck, base: Float, swing: Float, speed: Float) = base + swing * (0.5f + 0.5f * sin(clock * speed + speck.phase))

    private fun spark(x: Float, y: Float, scale: Float, alpha: Float, hot: Int, body: Int, glow: Int, glowScale: Float) {
        val w = (scale * 0.42f).coerceAtLeast(0.8f)
        val h = (scale * 1.5f).coerceAtLeast(1.4f)
        Draw.circle(x, y, h * glowScale * 0.35f, argb(alpha * 0.28f, glow))
        Draw.round(x - w / 2, y - h / 2, w, h, w / 2, argb(alpha, body))
        Draw.round(x - w / 2, y - h / 2, w, h * 0.4f, w / 2, argb(alpha * 0.9f, hot))
    }

    private fun mote(x: Float, y: Float, scale: Float, alpha: Float, rgb: Int, glow: Int, glowScale: Float) {
        val radius = (scale * 0.42f).coerceAtLeast(0.5f)
        Draw.circle(x, y, radius * glowScale, argb(alpha * 0.26f, glow))
        Draw.circle(x, y, radius, argb(alpha, rgb))
    }

    private fun argb(alpha: Float, rgb: Int) = ((alpha * 255f).roundToInt().coerceIn(0, 255) shl 24) or rgb
}
