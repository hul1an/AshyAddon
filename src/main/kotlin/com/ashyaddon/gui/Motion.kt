package com.ashyaddon.gui

/** A cubic bezier curve, written like the ones in CSS. */
class Ease(private val x1: Float, private val y1: Float, private val x2: Float, private val y2: Float) {

    fun at(progress: Float): Float {
        if (progress <= 0f) return 0f
        if (progress >= 1f) return 1f
        var low = 0f
        var high = 1f
        repeat(18) {
            val middle = (low + high) / 2
            if (bezier(middle, x1, x2) < progress) low = middle else high = middle
        }
        return bezier((low + high) / 2, y1, y2)
    }

    private fun bezier(t: Float, a: Float, b: Float): Float {
        val inverse = 1f - t
        return 3f * inverse * inverse * t * a + 3f * inverse * t * t * b + t * t * t
    }

    companion object {
        val STANDARD = Ease(0.18f, 0.88f, 0.2f, 1f)
        val SOFT = Ease(0.2f, 0.82f, 0.2f, 1f)
        val WIPE = Ease(0.42f, 0.05f, 0.58f, 0.95f)
    }
}

class Motion(initial: Float) {
    private var from = initial
    private var target = initial
    private var elapsed = 0f
    private var duration = 0f
    private var ease = Ease.STANDARD
    var value = initial
        private set
    var lastSeen = 0

    fun to(target: Float, seconds: Float, ease: Ease) {
        if (target == this.target) return
        from = value
        this.target = target
        this.ease = ease
        duration = seconds
        elapsed = 0f
    }

    fun snap(target: Float) {
        value = target
        this.target = target
        duration = 0f
    }

    fun advance(seconds: Float) {
        elapsed += seconds
        value = if (elapsed >= duration) target else from + (target - from) * ease.at(elapsed / duration)
    }
}

/** Every animated value in the menu by name, all moved on once a frame. */
class Motions {
    private val motions = HashMap<String, Motion>()
    private var lastNanos = 0L
    private var frame = 0
    private var pace = 1f

    /** Returns the seconds since the last frame. */
    fun beginFrame(reduced: Boolean): Float {
        pace = if (reduced) 0.2f else 1f
        val now = System.nanoTime()
        val delta = if (lastNanos == 0L) 0f else ((now - lastNanos) / 1e9f).coerceAtMost(0.5f)
        lastNanos = now
        frame++
        motions.values.removeIf { frame - it.lastSeen > UNUSED_FRAMES }
        motions.values.forEach { it.advance(delta) }
        return delta
    }

    fun of(key: String, initial: Float = 0f): Motion = motions.getOrPut(key) { Motion(initial) }.also { it.lastSeen = frame }

    /** Sends a value towards [target] and returns where it is now. */
    fun slide(key: String, target: Float, ms: Float, ease: Ease = Ease.STANDARD, initial: Float = 0f): Float {
        val motion = of(key, initial)
        motion.to(target, ms * pace / 1000f, ease)
        return motion.value
    }

    fun slide(key: String, on: Boolean, ms: Float, ease: Ease = Ease.STANDARD, initial: Float = 0f): Float = slide(key, if (on) 1f else 0f, ms, ease, initial)

    fun clear() {
        motions.clear()
        lastNanos = 0L
    }

    private companion object {
        const val UNUSED_FRAMES = 240
    }
}
