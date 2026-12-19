package com.ashyaddon.features.slayer

/** The time left in the Rift, from the action bar ("21m 31sф Left"). */
internal class RiftTime {
    /** Null until it's been shown in this lobby. */
    @Volatile var seconds: Int? = null
        private set

    fun reset() {
        seconds = null
    }

    fun onActionBar(text: String) {
        val (hours, minutes, left) = LEFT.find(text)?.destructured ?: return
        seconds = (hours.toIntOrNull() ?: 0) * 3600 + (minutes.toIntOrNull() ?: 0) * 60 + left.toInt()
    }

    private companion object {
        // the icon before "Left" depends on the resource pack
        val LEFT = Regex("(?:(\\d+)h ?)?(?:(\\d+)m ?)?(\\d+)s ?\\S? ?Left")
    }
}
