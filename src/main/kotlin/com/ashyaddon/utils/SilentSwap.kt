package com.ashyaddon.utils

import com.ashyaddon.events.TickStartEvent
import com.ashyaddon.events.WorldChangeEvent
import com.odtheking.odin.OdinMod.mc
import com.odtheking.odin.events.core.on

/**
 * Holds another hotbar slot for one action, one step per tick: select it, act, put the old slot back.
 * A slot change and a use in the same tick is something the hotbar keys can't do. Requests queue up to
 * [QUEUE_DEPTH] deep and are dropped after [QUEUE_LIFETIME] ticks.
 */
object SilentSwap {
    private const val QUEUE_DEPTH = 4
    private const val QUEUE_LIFETIME = 6

    private enum class Step { IDLE, ACT, RESTORE, SETTLE }
    private class Waiting(val slot: Int, val callback: Runnable, val dropped: Runnable?, val askedTick: Long)

    private val queued = ArrayDeque<Waiting>()
    private var tick = 0L
    private var step = Step.IDLE
    private var current: Waiting? = null
    private var original = 0

    /** True while the held slot is ours, and through the tick it goes back. */
    val isSilent get() = step != Step.IDLE

    init {
        on<TickStartEvent> {
            tick++
            queued.removeAll { (tick - it.askedTick > QUEUE_LIFETIME).also { old -> if (old) it.dropped?.run() } }
            advance()
        }
        on<WorldChangeEvent> { reset() }
    }

    fun free() = !isSilent && queued.isEmpty()

    fun useSlot(slot: Int, callback: Runnable, dropped: Runnable? = null): Boolean {
        if (slot !in 0..8 || queued.size >= QUEUE_DEPTH) {
            dropped?.run()
            return false
        }
        queued.addLast(Waiting(slot, callback, dropped, tick))
        return true
    }

    private fun advance() {
        val inventory = mc.player?.inventory ?: return reset()
        val menuOpen = mc.gui.screen() != null
        when (step) {
            Step.IDLE -> {
                if (menuOpen) return
                val next = queued.removeFirstOrNull() ?: return
                current = next
                original = inventory.selectedSlot
                inventory.selectedSlot = next.slot
                step = Step.ACT
            }
            Step.ACT -> {
                val acting = current ?: return reset()
                step = Step.RESTORE
                if (inventory.selectedSlot == acting.slot && !menuOpen) acting.callback.run() else acting.dropped?.run()
            }
            Step.RESTORE -> {
                // hotbar keys don't work in a menu, so the slot can't change back until it closes
                if (menuOpen) return
                if (inventory.selectedSlot == current?.slot) inventory.selectedSlot = original
                step = Step.SETTLE
                current = null
            }
            Step.SETTLE -> {
                step = Step.IDLE
                advance()
            }
        }
    }

    fun reset() {
        if (step == Step.ACT) current?.dropped?.run()
        queued.forEach { it.dropped?.run() }
        queued.clear()
        step = Step.IDLE
        current = null
    }
}
