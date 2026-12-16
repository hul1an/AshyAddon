package com.ashyaddon.utils

import com.ashyaddon.events.WorldChangeEvent
import com.odtheking.odin.events.TickEvent
import com.odtheking.odin.events.core.on
import java.util.concurrent.ConcurrentLinkedQueue

/** Server ticks as seen through Odin's server tick event, with arrival times for TPS and stall checks. */
object ServerClock {
    private const val RING = 64
    private const val STALL_MS = 150.0
    private val arrivals = LongArray(RING)
    private var head = 0
    private var filled = 0
    private var lastNanos = 0L
    var ticks = 0L
        private set
    private val onNext = ConcurrentLinkedQueue<Runnable>()

    init {
        on<TickEvent.Server> {
            val now = System.nanoTime()
            arrivals[head] = now
            head = (head + 1) % RING
            if (filled < RING) filled++
            lastNanos = now
            ticks++
            while (true) onNext.poll()?.run() ?: break
        }
        on<WorldChangeEvent> { reset() }
    }

    fun onNextTick(callback: Runnable) {
        onNext.add(callback)
    }

    fun pinging() = filled > 0

    fun msSinceTick() = if (filled == 0) -1.0 else (System.nanoTime() - lastNanos) / 1_000_000.0

    fun stalled() = filled >= 3 && msSinceTick() > STALL_MS

    /** At least three ticks in the last half second. */
    fun healthy(): Boolean {
        val floor = System.nanoTime() - 500_000_000L
        return (0 until minOf(filled, 3)).count { arrivals[(head - 1 - it + RING * 2) % RING] >= floor } >= 3
    }

    fun tps(windowMs: Long): Double {
        val floor = System.nanoTime() - windowMs * 1_000_000L
        var inWindow = 0
        var oldest = 0L
        var newest = 0L
        for (i in 0 until filled) {
            val at = arrivals[(head - 1 - i + RING * 2) % RING]
            if (at < floor) break
            if (inWindow == 0) newest = at
            oldest = at
            inWindow++
        }
        if (inWindow < 2 || newest == oldest) return -1.0
        return minOf(20.0, (inWindow - 1) / ((newest - oldest) / 1.0E9))
    }

    fun reset() {
        head = 0
        filled = 0
        lastNanos = 0L
        onNext.clear()
    }
}
