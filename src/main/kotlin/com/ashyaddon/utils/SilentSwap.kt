package com.ashyaddon.utils

import com.ashyaddon.events.TickStartEvent
import com.ashyaddon.events.WorldChangeEvent
import com.odtheking.odin.OdinMod.mc
import com.odtheking.odin.events.core.on

/**
 * Holds another hotbar slot server-side for one action: the slot is selected, the action runs (its
 * packets go out with that slot), and the real slot is put back before the frame. Requests queue
 * up to [QUEUE_DEPTH] deep and are dropped after [QUEUE_LIFETIME] ticks.
 */
object SilentSwap {
    private const val QUEUE_DEPTH = 4
    private const val QUEUE_LIFETIME = 4

    private class Waiting(val slot: Int, val reason: String, val callback: Runnable, val dropped: Runnable?, val askedTick: Long)

    private val queued = ArrayDeque<Waiting>()
    private var tick = 0L
    var isSilent = false
        private set
    var holder = "nobody"
        private set

    init {
        on<TickStartEvent> {
            tick++
            queued.removeAll { (tick - it.askedTick > QUEUE_LIFETIME).also { old -> if (old) it.dropped?.run() } }
            applyPending()
        }
        on<WorldChangeEvent> { reset() }
    }

    fun free() = queued.isEmpty()

    fun originalSlot() = mc.player?.inventory?.selectedSlot ?: 0

    fun useSlot(slot: Int?, reason: String, callback: Runnable, dropped: Runnable? = null): Boolean {
        if (slot == null || slot !in 0..8) return false
        if (queued.size >= QUEUE_DEPTH) {
            dropped?.run()
            return false
        }
        queued.addLast(Waiting(slot, reason, callback, dropped, tick))
        return true
    }

    /** Runs the next queued action now instead of waiting for the tick. */
    fun applyPending() {
        val next = queued.removeFirstOrNull() ?: return
        val inventory = mc.player?.inventory ?: return next.dropped?.run() ?: Unit
        val original = inventory.selectedSlot
        holder = next.reason
        isSilent = true
        inventory.selectedSlot = next.slot
        try {
            next.callback.run()
        } finally {
            inventory.selectedSlot = original
            isSilent = false
            holder = "nobody"
        }
    }

    fun reset() {
        queued.forEach { it.dropped?.run() }
        queued.clear()
    }
}
