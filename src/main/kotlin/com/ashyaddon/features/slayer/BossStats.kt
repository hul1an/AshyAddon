package com.ashyaddon.features.slayer

import com.odtheking.odin.OdinMod.mc
import com.odtheking.odin.utils.Color
import com.odtheking.odin.utils.render.roundedRect
import com.odtheking.odin.utils.render.text
import net.minecraft.client.gui.GuiGraphicsExtractor

/** How the macro has done since it was turned on. */
internal class BossStats {
    private var startedAt = 0L
    private var kills = 0
    private var fails = 0

    fun reset() {
        startedAt = 0
        kills = 0
        fails = 0
    }

    /** The macro can already be on in the main menu, so the time only runs once we're in a world. */
    fun begin() {
        if (startedAt == 0L) startedAt = System.currentTimeMillis()
    }

    fun won() {
        kills++
    }

    fun lost() {
        fails++
    }

    fun GuiGraphicsExtractor.draw() = if (startedAt == 0L) 0 to 0 else panel(kills, fails, System.currentTimeMillis() - startedAt)

    fun GuiGraphicsExtractor.example() = panel(12, 2, 4_980_000)

    private fun GuiGraphicsExtractor.panel(kills: Int, fails: Int, time: Long): Pair<Int, Int> {
        val seconds = time / 1000
        val rows = listOf(
            "Kills" to "$kills",
            "Fails" to "$fails",
            "Bosses/hr" to "%.1f".format(if (seconds == 0L) 0.0 else kills * 3600.0 / seconds),
            "Session" to "%d:%02d:%02d".format(seconds / 3600, seconds / 60 % 60, seconds % 60)
        )
        val width = PAD * 2 + GAP + rows.maxOf { mc.font.width(it.first) } + rows.maxOf { mc.font.width(it.second) }
        val height = PAD * 2 + rows.size * ROW - 3
        roundedRect(0, 0, width, height, 0xD0101014.toInt(), 5f)
        rows.forEachIndexed { row, (label, value) ->
            text(label, PAD, PAD + row * ROW, LABEL)
            text(value, width - PAD - mc.font.width(value), PAD + row * ROW)
        }
        return width to height
    }

    private companion object {
        const val PAD = 6
        const val GAP = 14
        const val ROW = 11
        val LABEL = Color(0xFF9A9AA8.toInt())
    }
}
