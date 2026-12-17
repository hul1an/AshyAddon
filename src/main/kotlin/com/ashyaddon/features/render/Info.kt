package com.ashyaddon.features.render

import com.ashyaddon.utils.ServerClock
import com.odtheking.odin.clickgui.settings.impl.BooleanSetting
import com.odtheking.odin.clickgui.settings.impl.ColorSetting
import com.odtheking.odin.clickgui.settings.impl.SelectorSetting
import com.odtheking.odin.features.Category
import com.odtheking.odin.features.Module
import com.odtheking.odin.utils.Color
import com.odtheking.odin.utils.ServerUtils
import com.odtheking.odin.utils.render.roundedRect
import com.odtheking.odin.utils.render.text
import net.minecraft.client.gui.GuiGraphicsExtractor

object Info : Module(
    name = "(A) Info",
    category = Category.RENDER,
    description = "TPS, FPS and ping on the HUD."
) {
    private enum class Layout { Vertical, Horizontal }

    private val tps by BooleanSetting("TPS", true, desc = "Shows the server's tick rate.")
    private val fps by BooleanSetting("FPS", true, desc = "Shows your frame rate.")
    private val ping by BooleanSetting("PING", true, desc = "Shows your ping to the server.")
    private val layout by SelectorSetting("Layout", Layout.Vertical, desc = "Whether the readouts are stacked in a column or run along one line.")
    private val labelColour by ColorSetting("Label Colour", Color(0xFF9A9AA8.toInt()), false, desc = "The colour of the TPS, FPS and PING labels. The numbers keep their own colours.")
    private val background by BooleanSetting("Background", true, desc = "Draws a plate behind the readouts.")

    private const val TPS_WINDOW_MS = 2000L
    private const val TEXT = 0xFFFFFFFF.toInt()
    private const val SLOW = 0xFFFFB74D.toInt()
    private const val STALLED = 0xFFFF5555.toInt()
    private const val PAD = 5
    private const val ROW_H = 11
    private const val GAP = 10

    private class Readout(val label: String, val value: String, val colour: Int)

    private val hud by HUD(name, "TPS, FPS and ping.", example = {
        draw(listOf(Readout("TPS", "20.00", TEXT), Readout("FPS", "144", TEXT), Readout("PING", "42 ms", TEXT)))
    }) {
        if (mc.player != null) draw(readouts())
    }

    private fun readouts(): List<Readout> {
        val out = ArrayList<Readout>(3)
        if (tps) {
            val rate = ServerClock.tps(TPS_WINDOW_MS)
            val stalled = ServerClock.stalled()
            out += Readout("TPS", if (stalled) "stall" else if (rate < 0.0) "--" else "%.2f".format(rate),
                if (stalled) STALLED else if (rate in 0.0..17.99) SLOW else TEXT)
        }
        if (fps) out += Readout("FPS", mc.fps.toString(), TEXT)
        if (ping) out += Readout("PING", if (ServerUtils.currentPing <= 0) "--" else "${ServerUtils.currentPing} ms", TEXT)
        return out
    }

    private fun GuiGraphicsExtractor.draw(rows: List<Readout>): Pair<Int, Int> {
        if (rows.isEmpty()) return 0 to 0
        val font = mc.font
        val width: Int
        val height: Int
        if (layout == Layout.Horizontal) {
            width = PAD * 2 + rows.sumOf { font.width(it.label) + 4 + font.width(it.value) } + GAP * (rows.size - 1)
            height = PAD * 2 + 8
        } else {
            width = PAD * 2 + rows.maxOf { font.width(it.label) } + GAP + rows.maxOf { font.width(it.value) }
            height = PAD * 2 + rows.size * ROW_H - 3
        }
        if (background) roundedRect(0, 0, width, height, 0xD0101014.toInt(), 4f)
        var x = PAD
        var y = PAD
        for (row in rows) {
            if (layout == Layout.Horizontal) {
                text(row.label, x, y, labelColour)
                x += font.width(row.label) + 4
                text(row.value, x, y, Color(row.colour))
                x += font.width(row.value) + GAP
            } else {
                text(row.label, PAD, y, labelColour)
                text(row.value, width - PAD - font.width(row.value), y, Color(row.colour))
                y += ROW_H
            }
        }
        return width to height
    }
}
