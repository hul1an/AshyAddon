package com.ashyaddon.features.ravenguard

import com.ashyaddon.Categories
import com.ashyaddon.events.WorldChangeEvent
import com.ashyaddon.utils.Places
import com.ashyaddon.utils.ScoreboardUtils
import com.google.gson.Gson
import com.google.gson.JsonObject
import com.odtheking.odin.clickgui.settings.impl.BooleanSetting
import com.odtheking.odin.events.MessageEvent
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Module
import com.odtheking.odin.utils.Color
import com.odtheking.odin.utils.ServerUtils
import com.odtheking.odin.utils.render.roundedRect
import com.odtheking.odin.utils.render.text
import net.fabricmc.loader.api.FabricLoader
import net.minecraft.client.gui.GuiGraphicsExtractor
import java.nio.file.Files

/** Kills and deaths come from Ravengard's "X was defeated by Y" lines; lifetime totals are kept per account. */
object RunStats : Module(
    name = "(A) Run Stats",
    category = Categories.RAVENGUARD,
    description = "Time, crowns, FPS, ping and K/D this session."
) {
    private val header by BooleanSetting("Header", true, desc = "Shows the panel's title.")
    private val background by BooleanSetting("Background", true, desc = "Draws a plate behind the numbers.")
    private val showTime by BooleanSetting("Run Time", true, desc = "Shows how long this run has taken.")
    private val showCrowns by BooleanSetting("Crowns", true, desc = "Shows the crowns you have picked up.")
    private val showFps by BooleanSetting("FPS", true, desc = "Shows your frame rate.")
    private val showPing by BooleanSetting("Ping", true, desc = "Shows your ping to the server.")
    private val showKills by BooleanSetting("Kills / Deaths", true, desc = "Shows your kills and deaths this session.")
    private val showCoords by BooleanSetting("Coords", false, desc = "Shows where you are standing.")

    private const val DEFEAT = " was defeated by "
    private val GROUPED = Regex("\\d{1,3}(?:,\\d{3})+")
    private const val PAD = 6
    private const val ROW_H = 11
    private const val GAP = 16
    private val gson = Gson()
    private val file = FabricLoader.getInstance().configDir.resolve("ashyaddon").resolve("runstats.json")
    private val stats = HashMap<String, IntArray>()
    private var loaded = false
    private var startMs = System.currentTimeMillis()
    private var crownBaseline = -1L
    private var runKills = 0
    private var runDeaths = 0

    private val hud by HUD("Run Stats", "Time, crowns, FPS, ping and K/D this session.", example = {
        draw(listOf("Time" to "4:12", "Crowns" to "1,250  +300", "K/D (run)" to "3 / 1", "FPS" to "144", "Ping" to "42ms"))
    }) { draw(rows()) }

    init {
        on<MessageEvent.Chat> { onChat(message) }
        on<WorldChangeEvent> {
            startMs = System.currentTimeMillis()
            crownBaseline = -1L
            runKills = 0
            runDeaths = 0
        }
    }

    private fun onChat(raw: String) {
        val index = raw.lowercase().indexOf(DEFEAT)
        if (index < 0) return
        val player = mc.player ?: return
        val victim = raw.substring(0, index).lowercase()
        val killer = raw.substring(index + DEFEAT.length).lowercase()
        val me = listOf(player.name.string, player.scoreboardName, player.gameProfile.name)
            .map { it.trim().lowercase() }.filter { it.length >= 3 }.distinct()
        if (me.isEmpty()) return
        val entry = entry(player.stringUUID)
        when {
            me.any { it in killer } -> { entry[0]++; runKills++ }
            me.any { it in victim } -> { entry[1]++; runDeaths++ }
            else -> return
        }
        save()
    }

    private fun rows(): List<Pair<String, String>> {
        val rows = ArrayList<Pair<String, String>>()
        if (showTime) rows += "Time" to formatTime(System.currentTimeMillis() - startMs)
        if (showCrowns) {
            val crowns = crowns()
            if (crowns >= 0) {
                if (crownBaseline < 0) crownBaseline = crowns
                val gained = crowns - crownBaseline
                rows += "Crowns" to "%,d".format(crowns) + (if (gained > 0) "  +%,d".format(gained) else "")
            }
        }
        val player = mc.player
        if (showKills && player != null) {
            rows += if (!Places.inTown() && mc.level != null) "K/D (run)" to "$runKills / $runDeaths"
            else entry(player.stringUUID).let { "K/D (life)" to "${it[0]} / ${it[1]}" }
        }
        if (showFps) rows += "FPS" to mc.fps.toString()
        if (showPing) rows += "Ping" to (if (ServerUtils.currentPing <= 0) "--" else "${ServerUtils.currentPing}ms")
        if (showCoords && player != null) rows += "XYZ" to "${player.x.toInt()} ${player.y.toInt()} ${player.z.toInt()}"
        return rows
    }

    private fun GuiGraphicsExtractor.draw(rows: List<Pair<String, String>>): Pair<Int, Int> {
        val labelW = rows.maxOfOrNull { mc.font.width(it.first) } ?: 0
        val valueW = rows.maxOfOrNull { mc.font.width(it.second) } ?: 0
        val headerH = if (header) 14 else 2
        var width = PAD + labelW + GAP + valueW + PAD
        if (header) width = maxOf(width, mc.font.width("Run Stats") + PAD * 2)
        val height = headerH + rows.size * ROW_H + PAD
        if (background) roundedRect(0, 0, width, height, 0xD0101014.toInt(), 5f)
        if (header) {
            text("Run Stats", PAD, PAD - 1, Color(0xFFC4A7FF.toInt()))
            fill(PAD, headerH - 2, width - PAD, headerH - 1, 0x40FFFFFF)
        }
        var y = headerH + 2
        for ((label, value) in rows) {
            text(label, PAD, y, Color(0xFF9A9AA8.toInt()))
            text(value, width - PAD - mc.font.width(value), y)
            y += ROW_H
        }
        return width to height
    }

    private fun crowns(): Long = GROUPED.findAll(ScoreboardUtils.sidebarText()).maxOfOrNull { it.value.replace(",", "").toLongOrNull() ?: -1L } ?: -1L

    private fun formatTime(ms: Long): String {
        val total = ms / 1000
        val hours = total / 3600
        val minutes = total % 3600 / 60
        val seconds = total % 60
        return if (hours > 0) "%d:%02d:%02d".format(hours, minutes, seconds) else "%d:%02d".format(minutes, seconds)
    }

    private fun entry(uuid: String): IntArray {
        if (!loaded) {
            loaded = true
            runCatching {
                if (Files.exists(file)) gson.fromJson(Files.readString(file), JsonObject::class.java)?.entrySet()?.forEach { (key, value) ->
                    val obj = value.asJsonObject
                    stats[key] = intArrayOf(obj["kills"].asInt, obj["deaths"].asInt)
                }
            }.onFailure { stats.clear() }
        }
        return stats.getOrPut(uuid) { IntArray(2) }
    }

    private fun save() {
        val root = JsonObject()
        for ((key, value) in stats) root.add(key, JsonObject().apply {
            addProperty("kills", value[0])
            addProperty("deaths", value[1])
        })
        runCatching {
            Files.createDirectories(file.parent)
            Files.writeString(file, gson.toJson(root))
        }
    }
}
