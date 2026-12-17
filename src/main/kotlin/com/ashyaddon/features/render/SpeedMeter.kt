package com.ashyaddon.features.render

import com.odtheking.odin.clickgui.settings.impl.BooleanSetting
import com.odtheking.odin.clickgui.settings.impl.ColorSetting
import com.odtheking.odin.clickgui.settings.impl.NumberSetting
import com.odtheking.odin.events.TickEvent
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Category
import com.odtheking.odin.features.Module
import com.odtheking.odin.utils.Color
import com.odtheking.odin.utils.render.roundedRect
import com.odtheking.odin.utils.render.text
import net.minecraft.client.gui.GuiGraphicsExtractor
import kotlin.math.sqrt

object SpeedMeter : Module(
    name = "(A) Speed Meter",
    category = Category.RENDER,
    description = "Live display of blocks per second."
) {
    private val seconds by NumberSetting("Graph Seconds", 5, 2..20, 1, desc = "How many seconds of history the graph shows.", unit = "s")
    private val width by NumberSetting("Width", 150, 90..320, 10, desc = "How wide the panel is.", unit = "px")
    private val showGraph by BooleanSetting("Graph", true, desc = "Shows the graph as well as the number.")
    private val showStats by BooleanSetting("Average And Best", true, desc = "Shows the average over the graph and the fastest you have gone.")
    private val showAir by BooleanSetting("Airtime Warning", true, desc = "Warns when you have been off the ground longer than a jump takes.")
    private val scaleFull by NumberSetting("Full Scale", 28.0, 5.0..60.0, 1.0, desc = "The speed at the top of the graph.", unit = "b/s")
    private val accent by ColorSetting("Accent", Color(0xFF9B5CF6.toInt()), true, desc = "The colour of the graph line.")

    private const val PAD = 6
    private const val GRAPH_H = 34
    // share of time in the air above which bunny hopping is probably flagging
    private const val AIR_WARN = 25f

    private var bps = FloatArray(100)
    private var air = BooleanArray(100)
    private var head = 0
    private var filled = 0
    private var best = 0f

    private val hud by HUD("Speed Meter", "Blocks per second with a graph of the last few seconds.", example = {
        draw(true)
        width to height()
    }) { draw(false) }

    init {
        on<TickEvent.End> {
            val player = mc.player ?: return@on run { filled = 0; head = 0 }
            val capacity = maxOf(20, seconds * 20)
            if (bps.size != capacity) {
                bps = FloatArray(capacity)
                air = BooleanArray(capacity)
                head = 0
                filled = 0
            }
            val dx = player.x - player.xo
            val dz = player.z - player.zo
            val value = (sqrt(dx * dx + dz * dz) * 20.0).toFloat()
            bps[head] = value
            air[head] = !player.onGround()
            head = (head + 1) % bps.size
            filled = minOf(filled + 1, bps.size)
            best = maxOf(best, value)
        }
    }

    private fun height() = PAD * 2 + 12 + (if (showStats || showAir) 11 else 0) + (if (showGraph) GRAPH_H + 4 else 0)

    private fun index(back: Int) = (head - 1 - back + bps.size * 2) % bps.size

    private fun GuiGraphicsExtractor.draw(example: Boolean) {
        val count = if (example) 0 else filled
        val now = if (count > 0) bps[index(0)] else 0f
        val average = if (count > 0) (0 until count).sumOf { bps[index(it)].toDouble() }.toFloat() / count else 0f
        val airShare = if (count > 0) (0 until count).count { air[index(it)] } * 100f / count else 0f
        roundedRect(0, 0, width, height(), 0xC0101014.toInt(), 4f)
        var y = PAD
        text("SPEED", PAD, y + 2, Color(0xFF9A9AA8.toInt()))
        val readout = "§l%.2f §r§7b/s".format(now)
        text(readout, width - PAD - mc.font.width(readout), y + 2)
        y += 12
        if (showStats || showAir) {
            if (showStats) text("§7avg %.2f · best %.2f".format(average, best), PAD, y)
            if (showAir) {
                val line = "air %.0f%%".format(airShare)
                text((if (airShare > AIR_WARN) "§c" else "§7") + line, width - PAD - mc.font.width(line), y)
            }
            y += 11
        }
        if (!showGraph || count < 2) return
        y += 4
        val graphW = width - PAD * 2
        val floor = y + GRAPH_H
        for (i in 0 until count) {
            val back = count - 1 - i
            val x = PAD + i * graphW / count
            val x1 = PAD + (i + 1) * graphW / count
            val h = ((bps[index(back)] / scaleFull).coerceIn(0.0, 1.0) * GRAPH_H).toInt()
            fill(x, floor - h, maxOf(x + 1, x1), floor, if (air[index(back)]) 0xFFE05555.toInt() else accent.rgba)
        }
        fill(PAD, floor, PAD + graphW, floor + 1, 0x2FFFFFFF)
    }

    override fun onEnable() {
        super.onEnable()
        head = 0
        filled = 0
        best = 0f
    }
}
