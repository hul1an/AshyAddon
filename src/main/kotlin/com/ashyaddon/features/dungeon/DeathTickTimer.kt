package com.ashyaddon.features.dungeon

import com.ashyaddon.events.WorldChangeEvent
import com.ashyaddon.utils.ServerClock
import com.odtheking.odin.clickgui.settings.impl.BooleanSetting
import com.odtheking.odin.events.PacketEvent
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Category
import com.odtheking.odin.features.Module
import com.odtheking.odin.utils.skyblock.dungeon.DungeonUtils
import net.minecraft.network.protocol.game.ClientboundSetTimePacket

/** Dead teammates revive on a 40 tick cycle that lines up with the server's game time. */
object DeathTickTimer : Module(
    name = "(A) Death Tick Timer",
    category = Category.DUNGEON,
    description = "Counts down to the next death tick while clearing a dungeon."
) {
    private val inTicks by BooleanSetting("Display In Ticks", false, desc = "Shows the countdown in ticks instead of seconds.")

    private const val CYCLE = 40
    @Volatile private var phase = -1

    private val hud by TextHUD("Death Tick", "Ticks until the next death tick.", example = { "§7Death Tick §a1.50s" }) {
        val left = ticksLeft()
        if (left < 0) return@TextHUD null
        val colour = when {
            left >= CYCLE * 0.66 -> "§a"
            left >= CYCLE * 0.33 -> "§6"
            else -> "§c"
        }
        "§7Death Tick $colour" + if (inTicks) "${left}t" else "%.2fs".format(left / 20f)
    }

    init {
        on<PacketEvent.Receive> {
            val time = packet as? ClientboundSetTimePacket ?: return@on
            phase = Math.floorMod(time.gameTime() - ServerClock.ticks, CYCLE.toLong()).toInt()
        }
        on<WorldChangeEvent> { phase = -1 }
    }

    private fun ticksLeft(): Int {
        if (phase < 0 || !DungeonUtils.inClear) return -1
        return CYCLE - Math.floorMod(phase + ServerClock.ticks, CYCLE.toLong()).toInt()
    }
}
