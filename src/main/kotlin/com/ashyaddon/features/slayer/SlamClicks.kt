package com.ashyaddon.features.slayer

/** Listens for Stonewrath's note block clicks: they climb in pitch while he aims, then stay on one pitch once he's locked on. */
internal class SlamClicks {
    private class Run {
        var pitch = 0f
        var at = 0L
        var rises = 0
        var repeats = 0
        val recent get() = System.currentTimeMillis() - at < GAP_MS
    }

    private val runs = HashMap<String, Run>()
    private val heard = ArrayDeque<String>()

    val climbing get() = runs.values.any { it.recent && it.rises >= RISES }
    val levelled get() = runs.values.any { it.recent && it.rises >= RISES && it.repeats >= REPEATS }

    fun reset() {
        runs.clear()
        heard.clear()
    }

    fun hear(sound: String, pitch: Float) {
        heard.addLast("$sound %.2f".format(pitch))
        if (heard.size > HEARD) heard.removeFirst()
        if ("note_block" !in sound) return
        val now = System.currentTimeMillis()
        val run = runs.getOrPut(sound) { Run() }
        when {
            !run.recent || pitch < run.pitch - SAME -> {
                run.rises = 0
                run.repeats = 0
            }
            pitch > run.pitch + SAME -> {
                run.rises++
                run.repeats = 0
            }
            // the same click can be sent twice at once
            now - run.at >= TWICE_MS -> run.repeats++
        }
        run.pitch = pitch
        run.at = now
    }

    override fun toString() = heard.joinToString()

    private companion object {
        const val RISES = 4
        const val REPEATS = 2
        const val SAME = 0.005f
        const val GAP_MS = 1000L
        const val TWICE_MS = 20L
        const val HEARD = 60
    }
}
