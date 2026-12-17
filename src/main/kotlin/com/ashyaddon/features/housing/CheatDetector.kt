package com.ashyaddon.features.housing

import com.ashyaddon.Categories
import com.ashyaddon.events.WorldChangeEvent
import com.ashyaddon.features.misc.AntiBot
import com.ashyaddon.utils.ashyMessage
import com.odtheking.odin.clickgui.settings.impl.BooleanSetting
import com.odtheking.odin.clickgui.settings.impl.ColorSetting
import com.odtheking.odin.clickgui.settings.impl.NumberSetting
import com.odtheking.odin.events.RenderExtractEvent
import com.odtheking.odin.events.TickEvent
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Module
import com.odtheking.odin.utils.Color
import com.odtheking.odin.utils.render.BoxStyle
import com.odtheking.odin.utils.render.drawStyledBox
import net.minecraft.core.BlockPos
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.Level
import java.util.UUID
import kotlin.math.abs
import kotlin.math.sqrt

object CheatDetector : Module(
    name = "(A) Cheat Detector",
    category = Categories.HOUSING,
    description = "Client sided anti-cheat that alerts you when someone might be cheating."
) {
    private val maxSpeed by NumberSetting("Max Speed", 1.2, 0.7..5.0, 0.05, desc = "How fast someone can move before it looks suspicious, in blocks per tick.", unit = "b/t")
    private val hoverTicks by NumberSetting("Hover Ticks", 20, 5..100, 1, desc = "How many ticks someone can hover before it looks suspicious.", unit = "t")
    private val threshold by NumberSetting("Threshold", 12.0, 3.0..60.0, 1.0, desc = "How much suspicious movement adds up before a player gets marked.")
    private val decay by NumberSetting("Decay", 0.08, 0.0..1.0, 0.01, desc = "How fast that total goes back down. Higher is more forgiving of lag.", unit = "/t")
    private val ignoreFlight by BooleanSetting("Ignore Flight", true, desc = "Doesn't count flying as suspicious. Housing owners can give players fly.")
    private val announce by BooleanSetting("Announce", true, desc = "Says something in chat the first time a player crosses the threshold.")
    private val colour by ColorSetting("Flag Colour", Color(0xFFFF3B3B.toInt()), true, desc = "The colour suspicious players are marked in.")

    // blocks of air under someone before they count as off the ground
    private const val CLEARANCE = 3
    private const val HOVER_EPSILON = 0.02
    // anything further in one tick is a teleport, not speed
    private const val TELEPORT = 20.0

    private class Watch {
        var seen = false
        var lastX = 0.0
        var lastY = 0.0
        var lastZ = 0.0
        var violations = 0.0
        var airTicks = 0
        var reason = ""
        var announced = false
    }

    private val watched = HashMap<UUID, Watch>()

    init {
        on<TickEvent.End> {
            val self = mc.player ?: return@on
            for (player in level.players()) {
                if (player !== self && !AntiBot.isBot(player)) examine(level, player, watched.getOrPut(player.uuid) { Watch() })
            }
            watched.keys.removeIf { level.getPlayerByUUID(it) == null }
        }

        on<RenderExtractEvent> {
            val level = mc.level ?: return@on
            for (player in level.players()) {
                if (isFlagged(player)) drawStyledBox(player.boundingBox, colour, BoxStyle.OUTLINE, false)
            }
        }

        on<WorldChangeEvent> { watched.clear() }
    }

    private fun examine(level: Level, player: Player, watch: Watch) {
        val x = player.x
        val y = player.y
        val z = player.z
        if (!watch.seen) {
            watch.seen = true
            watch.lastX = x
            watch.lastY = y
            watch.lastZ = z
            return
        }
        val dx = x - watch.lastX
        val dy = y - watch.lastY
        val dz = z - watch.lastZ
        watch.lastX = x
        watch.lastY = y
        watch.lastZ = z
        watch.violations = maxOf(0.0, watch.violations - decay)
        val horizontal = sqrt(dx * dx + dz * dz)
        val riding = player.isPassenger
        if (!riding && horizontal > maxSpeed && horizontal < TELEPORT) {
            watch.violations++
            watch.reason = "moving too fast"
        }
        if (clearBelow(level, player) && !riding && !player.isInWater && !player.isFallFlying) watch.airTicks++ else watch.airTicks = 0
        if (!ignoreFlight && watch.airTicks > hoverTicks && abs(dy) < HOVER_EPSILON) {
            watch.violations++
            watch.reason = "hovering"
        }
        if (watch.violations >= threshold && !watch.announced) {
            watch.announced = true
            if (announce) ashyMessage("${player.gameProfile.name} might be cheating (${watch.reason}), could be wrong.")
        }
    }

    private fun clearBelow(level: Level, player: Player) =
        (1..CLEARANCE).all { level.getBlockState(BlockPos.containing(player.x, player.y - it, player.z)).isAir }

    fun isFlagged(player: Player): Boolean {
        if (!enabled) return false
        val watch = watched[player.uuid] ?: return false
        return watch.violations >= threshold
    }

    override fun onEnable() {
        super.onEnable()
        watched.clear()
    }

    override fun onDisable() {
        super.onDisable()
        watched.clear()
    }
}
