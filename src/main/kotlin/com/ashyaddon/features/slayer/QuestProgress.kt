package com.ashyaddon.features.slayer

import com.ashyaddon.utils.ScoreboardUtils

/** How many kills the boss is away. The sidebar counts combat XP, so this goes by what a kill has been worth. */
internal class QuestProgress {
    private var done = 0.0
    private var gained = 0.0
    private var kills = 0

    /** Null until a kill has been seen. */
    fun killsLeft(): Double? {
        val lines = ScoreboardUtils.plain().lines()
        val (now, total) = lines.getOrNull(lines.indexOfFirst { "bloodfiend" in it } + 1)?.let(PROGRESS::find)
            ?.let { amount(it.groupValues[1], it.groupValues[2]) to amount(it.groupValues[3], it.groupValues[4]) } ?: return null
        if (now > done && done > 0) {
            gained += now - done
            kills++
        }
        done = now
        return if (kills == 0) null else (total - now) / (gained / kills)
    }

    private fun amount(number: String, thousands: String) = number.replace(",", "").toDouble() * if (thousands.isEmpty()) 1 else 1000

    private companion object {
        val PROGRESS = Regex("(\\d[\\d,.]*)(k?)/(\\d[\\d,.]*)(k?)")
    }
}
