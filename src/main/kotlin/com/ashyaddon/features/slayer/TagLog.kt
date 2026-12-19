package com.ashyaddon.features.slayer

import com.odtheking.odin.OdinMod

/** Writes name tags to the game log as they come, change and go, to tell the boss's phases apart by. */
internal class TagLog {
    private var shown: Map<Int, String> = emptyMap()

    fun reset() {
        shown = emptyMap()
    }

    /** [now] is the text of every tag by entity id, [ticks] how far into the fight it is. */
    fun update(now: Map<Int, String>, ticks: Int, health: Double) {
        for ((id, text) in now) {
            val old = shown[id]
            if (old == null) write(ticks, health, "new '$text'")
            else if (shape(old) != shape(text)) write(ticks, health, "'$old' -> '$text'")
        }
        for ((id, text) in shown) if (id !in now) write(ticks, health, "gone '$text'")
        shown = now
    }

    // health and countdowns tick all the time
    private fun shape(text: String) = text.replace(NUMBER, "#")

    private fun write(ticks: Int, health: Double, what: String) =
        OdinMod.logger.info("[Vampire Macro] tag at ${"%.2f".format(ticks / 20.0)}s, ${health.toInt()} HP: $what")

    private companion object {
        val NUMBER = Regex("\\d[\\d.,]*")
    }
}
