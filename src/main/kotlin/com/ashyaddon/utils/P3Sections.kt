package com.ashyaddon.utils

import com.ashyaddon.events.WorldChangeEvent
import com.odtheking.odin.events.MessageEvent
import com.odtheking.odin.events.core.on
import com.odtheking.odin.utils.noControlCodes
import com.odtheking.odin.utils.skyblock.dungeon.DungeonUtils

/** The P3 section being done, read from chat. A section ends once its gate is down and its last device is done. */
object P3Sections {
    private val LAST_OF_SECTION = Regex("(?:completed a device!|activated a terminal!|activated a lever!) \\((\\d+)/\\1\\)$")
    private const val P3_START = "[BOSS] Goldor: Who dares trespass into my domain?"
    private const val GATE_DESTROYED = "The gate has been destroyed!"

    /** 1 to 4, 0 outside P3. */
    var current = 0
        private set
    /** Goes up each time P3 starts. */
    var runs = 0
        private set
    private var gateDown = false
    private var sectionDone = false

    init {
        // after the modules, so a line that ends a section still finds them in it
        on<MessageEvent.Chat>(priority = -10) { track(message.noControlCodes.trim()) }
        on<WorldChangeEvent> { current = 0 }
    }

    private fun track(line: String) {
        if (line == P3_START && DungeonUtils.inDungeons && DungeonUtils.isFloor(7)) {
            current = 1
            runs++
            gateDown = false
            sectionDone = false
            return
        }
        if (current == 0) return
        if (line == GATE_DESTROYED) gateDown = true
        else if (LAST_OF_SECTION.containsMatchIn(line)) sectionDone = true
        else return
        if (gateDown && sectionDone) {
            current = if (current >= 4) 0 else current + 1
            gateDown = false
            sectionDone = false
        }
    }
}
