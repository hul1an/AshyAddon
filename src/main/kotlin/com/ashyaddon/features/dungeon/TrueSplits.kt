package com.ashyaddon.features.dungeon

import com.ashyaddon.events.WorldChangeEvent
import com.odtheking.odin.clickgui.settings.impl.BooleanSetting
import com.odtheking.odin.clickgui.settings.impl.SelectorSetting
import com.odtheking.odin.events.MessageEvent
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Category
import com.odtheking.odin.features.Module
import com.odtheking.odin.utils.Color
import com.odtheking.odin.utils.handlers.ServerTick
import com.odtheking.odin.utils.noControlCodes
import com.odtheking.odin.utils.render.text
import com.odtheking.odin.utils.skyblock.dungeon.DungeonUtils
import net.minecraft.client.gui.GuiGraphicsExtractor

/** F7 phase times from server ticks next to the wall clock, so lag spikes show as the gap between the two. */
object TrueSplits : Module(
    name = "(A) True Splits",
    category = Category.DUNGEON,
    description = "Real F7 phase times based on server ticks and not the wall clock."
) {
    private enum class Separator { Arrow, Space }
    private enum class TimeFormat { Seconds, Rounded }

    private val separator by SelectorSetting("Separator", Separator.Arrow, desc = "What sits between two split times.")
    private val alignSplits by BooleanSetting("Align Splits", true, desc = "Lines the times up in a column.")
    private val timeFormat by SelectorSetting("Time Format", TimeFormat.Seconds, desc = "Seconds shows the fraction, Rounded shows whole minutes past a minute.")

    private enum class Phase(val label: String, val rgb: Int, val trigger: String?) {
        CLEAR("Blood Open", 0x00AA00, "[NPC] Mort: Here, I found this map when I first entered the dungeon."),
        WATCHER("Blood Camp", 0x55FFFF, null),
        PORTAL("Portal", 0xFF55FF, "[BOSS] The Watcher: You have proven yourself. You may pass."),
        MAXOR("Maxor", 0xAA00AA, "[BOSS] Maxor: WELL! WELL! WELL! LOOK WHO'S HERE!"),
        STORM("Storm", 0x00AAAA, "[BOSS] Storm: Pathetic Maxor, just like expected."),
        TERMINALS("Terminals", 0xFFAA00, "[BOSS] Goldor: Who dares trespass into my domain?"),
        GOLDOR("Goldor", 0xFFAA00, "The Core entrance is opening!"),
        NECRON("Necron", 0xFF5555, "[BOSS] Necron: You went further than any human before, congratulations."),
        P5("Dragons", 0xAA0000, "[BOSS] Necron: All this, for nothing..."),
        END("End", 0, null)
    }

    private class Start(val millis: Long, val ticks: Long)
    private class Split(val name: String, val rgb: Int, val real: Double, val tick: Double)

    private val BLOOD_START = setOf(
        "[BOSS] The Watcher: Ah, we meet again...",
        "[BOSS] The Watcher: Ah, you've finally arrived.",
        "[BOSS] The Watcher: Congratulations, you made it through the Entrance.",
        "[BOSS] The Watcher: I'm starting to get tired of seeing you around here...",
        "[BOSS] The Watcher: Oh.. hello?",
        "[BOSS] The Watcher: So you made it this far... interesting.",
        "[BOSS] The Watcher: Things feel a little more roomy now, eh?",
        "[BOSS] The Watcher: You've managed to scratch and claw your way here, eh?"
    )
    private const val RUN_END = "> EXTRA STATS <"
    private const val SEPARATOR_COLOR = 0xFF55FFFF.toInt()
    private const val REAL_COLOR = 0xFF55FF55.toInt()
    private const val PAREN_COLOR = 0xFF555555.toInt()
    private const val TICK_COLOR = 0xFFAAAAAA.toInt()
    private const val BOSS_ENTRY_COLOR = 0xFFB0FFF7.toInt()
    private const val LINE = 10

    private val starts = HashMap<Phase, Start>()

    private val hud by HUD(name, "Tick-accurate F7 splits.", example = {
        draw(listOf(Split("Blood Open", 0x00AA00, 31.42, 30.95), Split("Blood Camp", 0x55FFFF, 18.07, 17.6), Split("Boss Entry", 0xB0FFF7, 58.3, 57.2)))
    }) {
        if (DungeonUtils.inDungeons && DungeonUtils.isFloor(7) && starts.isNotEmpty()) draw(splits())
    }

    init {
        on<WorldChangeEvent> { starts.clear() }
        on<MessageEvent.Chat> {
            val line = message.noControlCodes.trim()
            val phase = when {
                line in BLOOD_START -> Phase.WATCHER
                line == RUN_END -> Phase.END
                else -> Phase.entries.firstOrNull { it.trigger == line }
            } ?: return@on
            if (phase !in starts) starts[phase] = Start(System.currentTimeMillis(), ServerTick.now)
        }
    }

    private fun splits(): List<Split> {
        val entered = Phase.entries.filter { it != Phase.END && it in starts }.sortedBy { starts[it]!!.millis }
        val end = starts[Phase.END]
        val nowMillis = end?.millis ?: System.currentTimeMillis()
        val nowTicks = end?.ticks ?: ServerTick.now
        val out = ArrayList<Split>()
        for ((i, phase) in entered.withIndex()) {
            val start = starts[phase]!!
            if (phase == Phase.MAXOR) starts[Phase.CLEAR]?.let { clear ->
                out += Split("Boss Entry", BOSS_ENTRY_COLOR, (start.millis - clear.millis) / 1000.0, (start.ticks - clear.ticks) / 20.0)
            }
            val next = entered.getOrNull(i + 1)?.let { starts[it] }
            out += Split(phase.label, phase.rgb, ((next?.millis ?: nowMillis) - start.millis) / 1000.0, ((next?.ticks ?: nowTicks) - start.ticks) / 20.0)
        }
        return out
    }

    private fun GuiGraphicsExtractor.draw(splits: List<Split>): Pair<Int, Int> {
        val font = mc.font
        val sep = if (separator == Separator.Space) "   " else " ➜ "
        val nameColumn = if (alignSplits) splits.maxOfOrNull { font.width(it.name) } ?: 0 else 0
        val realColumn = if (alignSplits) splits.maxOfOrNull { font.width(format(it.real)) } ?: 0 else 0
        var widest = 0
        var y = 0
        for (split in splits) {
            val real = format(split.real)
            var x = 0
            text(split.name, x, y, Color(0xFF000000.toInt() or split.rgb))
            x += if (nameColumn > 0) nameColumn else font.width(split.name)
            text(sep, x, y, Color(SEPARATOR_COLOR))
            x += font.width(sep)
            text(real, x, y, Color(REAL_COLOR))
            x += (if (realColumn > 0) realColumn else font.width(real)) + font.width(" ")
            text("(", x, y, Color(PAREN_COLOR))
            x += font.width("(")
            val tick = format(split.tick)
            text(tick, x, y, Color(TICK_COLOR))
            x += font.width(tick)
            text(")", x, y, Color(PAREN_COLOR))
            widest = maxOf(widest, x + font.width(")"))
            y += LINE
        }
        return widest to y
    }

    private fun format(seconds: Double): String =
        if (timeFormat == TimeFormat.Rounded && seconds >= 60.0) "${seconds.toInt() / 60}m ${hundredths(seconds % 60.0)}s" else "${hundredths(seconds)}s"

    private fun hundredths(seconds: Double): String {
        val centis = (Math.round(seconds * 1000.0) + 5) / 10
        return "${centis / 100}.${(centis % 100).toString().padStart(2, '0')}"
    }
}
