package com.ashyaddon.features.variants

import com.ashyaddon.events.TickStartEvent
import com.odtheking.odin.clickgui.settings.RenderableSetting.Companion.withDependency
import com.odtheking.odin.clickgui.settings.impl.BooleanSetting
import com.odtheking.odin.clickgui.settings.impl.NumberSetting
import com.odtheking.odin.clickgui.settings.impl.SelectorSetting
import com.odtheking.odin.events.TerminalEvent
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Category
import com.odtheking.odin.features.Module
import com.odtheking.odin.utils.skyblock.dungeon.DungeonUtils
import com.odtheking.odin.utils.skyblock.dungeon.terminals.TerminalTypes
import com.odtheking.odin.utils.skyblock.dungeon.terminals.TerminalUtils
import com.odtheking.odin.utils.skyblock.dungeon.terminals.terminalhandler.TerminalHandler
import kotlin.random.Random

/** Clicks the solution Odin's Terminal Solver works out, either in bursts or one click at a time. */
object AshyTerminalSolver : Module(
    name = "Ashy Terminal Solver",
    category = Category.BOSS,
    description = "Solves P3 terminals for you, using Odin's terminal solutions."
) {
    private enum class Mode(private val label: String) {
        BURST("Burst"), SINGLE("Single"), ADAPTIVE("Adaptive");
        override fun toString() = label
    }

    private val mode by SelectorSetting("Mode", Mode.ADAPTIVE, desc = "Burst clicks several slots at once, Single one at a time, Adaptive bursts short terminals and singles long ones.")
    private val dungeonsOnly by BooleanSetting("Dungeons Only", false, desc = "Only clicks terminals inside a dungeon, not in the simulator.")
    private val firstClickDelay by NumberSetting("First Click Delay", 400.0, 0.0..1000.0, 10.0, desc = "How long to wait after a terminal opens before the first click.", unit = "ms")
    private val clickDelay by NumberSetting("Click Delay", 150.0, 0.0..1000.0, 10.0, desc = "The gap between single clicks.", unit = "ms").withDependency { mode != Mode.BURST }
    private val burstAmount by NumberSetting("Burst Amount", 5, 1..30, 1, desc = "How many clicks go out in one burst.").withDependency { mode != Mode.SINGLE }
    private val burstDelay by NumberSetting("Burst Delay", 600.0, 0.0..1500.0, 25.0, desc = "The gap between bursts.", unit = "ms").withDependency { mode == Mode.BURST }
    private val randomization by NumberSetting("Randomization", 100.0, 0.0..300.0, 10.0, desc = "Up to this much extra time is added to each gap.", unit = "ms")
    private val numbers by BooleanSetting("Click In Order", true, desc = "Solves the numbers terminal.")
    private val panes by BooleanSetting("Correct Panes", true, desc = "Solves the panes terminal.")
    private val rubix by BooleanSetting("Same Colour", true, desc = "Solves the colour terminal.")
    private val startsWith by BooleanSetting("Starts With", true, desc = "Solves the starts with terminal.")
    private val select by BooleanSetting("Select All", true, desc = "Solves the select all terminal.")

    private var openedAt = 0L
    private var nextAt = 0L

    init {
        on<TerminalEvent.Open> {
            openedAt = System.currentTimeMillis()
            nextAt = openedAt + firstClickDelay.toLong()
        }
        on<TickStartEvent> {
            val term = TerminalUtils.currentTerm ?: return@on
            if (dungeonsOnly && !DungeonUtils.inDungeons) return@on
            if (!wanted(term.type) || term.solution.isEmpty()) return@on
            val now = System.currentTimeMillis()
            if (now < nextAt) return@on
            val burst = when (mode) {
                Mode.BURST -> true
                Mode.SINGLE -> false
                Mode.ADAPTIVE -> term.solution.size <= burstAmount
            }
            repeat(if (burst) burstAmount else 1) {
                val slot = term.solution.firstOrNull() ?: return@repeat
                val button = if (term.canClick(slot, TerminalHandler.LEFT_CLICK)) TerminalHandler.LEFT_CLICK else TerminalHandler.RIGHT_CLICK
                term.click(slot, button, true)
            }
            val gap = if (burst && mode == Mode.BURST) burstDelay else clickDelay
            nextAt = now + gap.toLong() + Random.nextLong((randomization.toLong()).coerceAtLeast(0) + 1)
        }
    }

    private fun wanted(type: TerminalTypes) = when (type) {
        TerminalTypes.NUMBERS -> numbers
        TerminalTypes.PANES -> panes
        TerminalTypes.RUBIX -> rubix
        TerminalTypes.STARTS_WITH -> startsWith
        TerminalTypes.SELECT -> select
        TerminalTypes.MELODY -> false
    }
}
