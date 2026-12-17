package com.ashyaddon.features.misc

import com.ashyaddon.Categories
import com.ashyaddon.events.WorldChangeEvent
import com.ashyaddon.utils.HypixelGame
import com.ashyaddon.utils.ashyMessage
import com.odtheking.odin.clickgui.settings.impl.BooleanSetting
import com.odtheking.odin.clickgui.settings.impl.NumberSetting
import com.odtheking.odin.clickgui.settings.impl.StringSetting
import com.odtheking.odin.events.TickEvent
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Module
import com.odtheking.odin.utils.sendCommand
import kotlin.math.roundToInt
import kotlin.random.Random

object PvpAutoplay : Module(
    name = "(A) PvP Autoplay",
    category = Categories.MISC,
    description = "Queues the same game again when a game puts you back in the lobby."
) {
    private val delay by NumberSetting("Delay", 3.0, 0.0..20.0, 0.5, desc = "How long to wait in the lobby before joining the next game.", unit = "s")
    private val override by StringSetting("Mode", "", 64, desc = "Join this game instead of the one you just played, as /play spells it: bedwars_eight_one for solo Bed Wars. Empty plays the same game again.", placeholder = "")
    private val announce by BooleanSetting("Announce", true, desc = "Says in chat which game it is about to join.")

    private var seen = 0L
    private var playing: String? = null
    private var countdown = -1
    private var queueing: String? = null

    init {
        HypixelGame.wanted = { enabled }

        on<WorldChangeEvent> { countdown = -1 }

        on<TickEvent.End> {
            val where = HypixelGame.where
            if (where != null && where.answer != seen) {
                seen = where.answer
                if (where.inGame) {
                    playing = if (where.gametype.equals("SKYBLOCK", true)) null else where.mode.lowercase()
                    countdown = -1
                } else if (playing != null) {
                    queueing = override.trim().ifEmpty { playing }?.lowercase()
                    playing = null
                    countdown = (delay * 20.0).roundToInt() + Random.nextInt(11)
                }
            }
            if (countdown >= 0 && --countdown < 0) send()
        }
    }

    private fun send() {
        val game = queueing ?: return
        if (mc.connection == null || !HypixelGame.onHypixel()) return
        if (announce) ashyMessage("Joining $game.")
        sendCommand("play $game")
        queueing = null
    }

    override fun onEnable() {
        super.onEnable()
        HypixelGame.ask()
    }

    override fun onDisable() {
        super.onDisable()
        countdown = -1
        playing = null
    }
}
