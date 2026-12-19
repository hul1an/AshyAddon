package com.ashyaddon.features.slayer

import kotlin.math.max

/** A hit that could be on its way: when we'd see it land, the hearts it takes and the chance of it catching us. */
internal class Hit(val what: String, val at: Long, val hearts: Double, val chance: Double) {
    /** One that would kill us counts for more than its hearts. */
    fun worth(left: Double) = hearts * chance * if (hearts >= left) 3 else 1
}

/** Picks when to use Holy Ice: it lasts 1.5 seconds and then has to recharge, so one use should catch as much as it can. */
internal object IcePlan {
    const val LASTS_MS = 1500L
    const val COOLDOWN_MS = 4100L
    private const val STEP_MS = 50
    private const val STEPS = 160
    private const val COOLDOWN_STEPS = (COOLDOWN_MS / STEP_MS).toInt()
    // hearts a use has to be good for
    private const val WORTH = 1.0

    /**
     * Milliseconds until the best moment to use it, or null if nothing coming is worth it. [upFrom] is when it would be up if used now.
     * It waits for as long as waiting costs nothing, because what's coming gets clearer.
     */
    fun wait(hits: List<Hit>, left: Double, upFrom: Long, readyIn: Long, lead: Double): Long? {
        val saves = DoubleArray(STEPS) { step -> hits.sumOf { it.worth(left) * cover((it.at - upFrom - step * STEP_MS) / 1000.0, lead) } }
        // the most that can still be saved from each step on
        val best = DoubleArray(STEPS + 1)
        fun used(step: Int) = saves[step] + best[minOf(step + COOLDOWN_STEPS, STEPS)]
        for (step in STEPS - 1 downTo 0) best[step] = max(best[step + 1], used(step))
        val first = (max(0L, readyIn) + STEP_MS - 1) / STEP_MS
        return (first.toInt() until STEPS).firstOrNull { saves[it] >= WORTH && used(it) > best[it + 1] }?.let { it.toLong() * STEP_MS }
    }

    /** How sure it is to catch a hit that lands [after] seconds into it. Near both ends lag can push the hit out. */
    private fun cover(after: Double, lead: Double) = when {
        after < 0.1 -> 0.0
        after < lead -> 0.6 + 0.4 * (after - 0.1) / (lead - 0.1)
        after <= 1.15 -> 1.0
        after <= 1.4 -> 1.0 - 0.6 * (after - 1.15) / 0.25
        else -> 0.0
    }
}
