package com.ashyaddon.utils

import com.odtheking.odin.features.Module
import com.ashyaddon.events.TickStartEvent
import com.ashyaddon.events.WorldChangeEvent
import com.google.gson.JsonParser
import com.odtheking.odin.OdinMod.mc
import com.odtheking.odin.events.MessageEvent
import com.odtheking.odin.events.core.on
import com.odtheking.odin.utils.sendCommand

/** Where on Hypixel we are, from /locraw after each server switch. Only asks while one of [wanted] is on. */
object HypixelGame {
    class Where(val gametype: String, val mode: String, val inGame: Boolean, val answer: Long)

    @Volatile
    var where: Where? = null
        private set
    val wanted = ArrayList<Module>()

    // the server ignores /locraw sent straight after the switch
    private const val ASK_DELAY_TICKS = 20
    private var askIn = -1
    private var asked = false

    fun onHypixel() = mc.currentServer?.ip?.lowercase()?.contains("hypixel") == true

    /** Off Hypixel there is nothing to protect, so the Housing modules work everywhere. */
    fun inHousing() = !onHypixel() || where?.gametype.equals("HOUSING", true)

    fun ask() {
        askIn = ASK_DELAY_TICKS
    }

    init {
        on<WorldChangeEvent> {
            where = null
            if (level != null && wanted.any { it.enabled }) ask()
        }

        on<TickStartEvent> {
            if (askIn < 0 || --askIn > 0) return@on
            askIn = -1
            if (!onHypixel() || mc.player == null) return@on
            asked = true
            sendCommand("locraw")
        }

        on<MessageEvent.Chat> {
            if (!message.startsWith("{\"server\":")) return@on
            val json = runCatching { JsonParser.parseString(message).asJsonObject }.getOrNull() ?: return@on
            if (asked) cancel()
            asked = false
            val lobby = json.has("lobbyname")
            where = Where(json.get("gametype")?.asString ?: "", json.get("mode")?.asString ?: "", !lobby && json.has("mode"), System.nanoTime())
        }
    }
}
