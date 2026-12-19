package com.ashyaddon.features.slayer

import com.ashyaddon.Categories
import com.ashyaddon.events.MotionEvent
import com.ashyaddon.events.MoveInputEvent
import com.ashyaddon.events.TickStartEvent
import com.ashyaddon.events.WorldChangeEvent
import com.ashyaddon.utils.ScoreboardUtils
import com.ashyaddon.utils.SlayerBoss
import com.ashyaddon.utils.ashyMessage
import com.odtheking.odin.clickgui.settings.impl.NumberSetting
import com.odtheking.odin.events.MessageEvent
import com.odtheking.odin.events.PacketEvent
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Module
import com.odtheking.odin.utils.skyblock.Island
import com.odtheking.odin.utils.skyblock.LocationUtils
import net.minecraft.client.player.LocalPlayer
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket
import net.minecraft.network.protocol.game.ServerboundChatCommandPacket
import net.minecraft.network.protocol.game.ServerboundChatCommandSignedPacket

/** Nebula farms the vampires, we fight the boss and ring Maddox for the next one. */
object VampireMacro : Module(
    name = "(A) Vampire Macro",
    category = Categories.SLAYER,
    description = "Runs tier IV Vampire Slayer with Nebula. Turn Nebula's melon macro off before you start this."
) {
    private val cps by NumberSetting("CPS", 9.0, 4.0..11.5, 0.5, desc = "Clicks a second on the boss, its Clotgoyles and the Killer Spring.")
    private val aimSpeed by NumberSetting("Aim Speed", 40.0, 10.0..100.0, 5.0, desc = "How fast your aim is pulled onto the target.", unit = "%")
    private val impelPause by NumberSetting("Impel Pause", 1.5, 0.5..3.0, 0.1, desc = "How long to let go after an Impel order, so Nebula can do it.", unit = "s")
    private val slamLock by NumberSetting("Leave Skulls After", 2.2, 1.0..4.0, 0.1, desc = "How long to stand on the skulls once the boss is in the air. Too short and he follows you off them.", unit = "s")

    private enum class State(val says: String) {
        STARTING(""),
        FARMING("Nebula is farming vampires."),
        FIGHTING("Boss is up, fighting it."),
        CALLING("Calling Maddox.")
    }

    private const val NEBULA = "n macro Vampiric Melon Macro"

    private val fight = VampireFight({ cps }, { aimSpeed }, { impelPause }, { slamLock })
    private val call = MaddoxCall()
    private var state = State.STARTING
    private var since = 0L
    private var nebulaOn = false

    init {
        on<TickStartEvent> {
            val self = mc.player ?: return@on
            if (!LocationUtils.isCurrentArea(Island.Rift)) return@on stop("you're not in the Rift")
            if (state == State.CALLING) {
                call.tick(self)?.let { stop(it) }
                return@on
            }
            if (mc.gui.screen() != null) return@on fight.letGo()
            val boss = SlayerBoss.sightings().firstOrNull { it.part() == SlayerBoss.Part.BLOODFIEND && it.mine() }
            when (state) {
                State.STARTING -> go(if (boss != null) State.FIGHTING else if (questRunning()) State.FARMING else State.CALLING)
                // the last boss's body is still around for a moment
                State.FARMING -> if (boss != null && System.currentTimeMillis() - since > BODY_MS) go(State.FIGHTING)
                else -> fightTick(self, boss)
            }
        }
        on<MoveInputEvent> { mc.player?.let { fight.steer(it, input) } }
        on<MotionEvent.Post> { mc.player?.let { fight.sentMotion(it) } }
        on<MessageEvent.Chat> {
            val line = message.trim()
            when {
                line.startsWith("SLAYER QUEST STARTED!") -> go(State.FARMING)
                line.startsWith("SLAYER QUEST FAILED!") -> stop("the quest failed")
                state == State.FIGHTING && (line.startsWith("NICE! SLAYER BOSS SLAIN!") || line.startsWith("SLAYER QUEST COMPLETE!")) -> go(State.CALLING)
                state == State.CALLING -> call.onChat(component)
            }
        }
        on<PacketEvent.Receive> {
            if (state != State.FIGHTING) return@on
            when (val packet = packet) {
                is ClientboundSetTitleTextPacket -> fight.sawTitle(packet.text().string)
                is ClientboundSetSubtitleTextPacket -> fight.sawTitle(packet.text().string)
            }
        }
        on<PacketEvent.Send> {
            val command = (packet as? ServerboundChatCommandPacket)?.command() ?: (packet as? ServerboundChatCommandSignedPacket)?.command()
            if (command == NEBULA) {
                // Nebula takes its command before it gets this far; Hypixel must never see it
                cancel()
                nebulaOn = false
                stop("Nebula didn't take its command, so it was blocked from going to Hypixel")
            } else if (state == State.CALLING) call.sawPacket(packet)
        }
        on<WorldChangeEvent> {
            // the command is a toggle, so if Nebula already stopped itself, sending it would start it again
            val farming = nebulaOn
            nebulaOn = false
            stop(if (farming) "you changed worlds, so check Nebula's macro is off" else "you changed worlds")
        }
    }

    override fun onEnable() {
        super.onEnable()
        state = State.STARTING
        nebulaOn = false
        fight.reset()
    }

    override fun onDisable() {
        if (state == State.CALLING) call.finish()
        fight.reset()
        nebula(false)
        state = State.STARTING
        super.onDisable()
    }

    private fun fightTick(self: LocalPlayer, boss: SlayerBoss.Sighting?) {
        if (boss == null && ScoreboardUtils.contains("boss slain")) go(State.CALLING)
        else fight.tick(self, boss)
    }

    private fun questRunning() = ScoreboardUtils.contains("bloodfiend") && !ScoreboardUtils.contains("boss slain")

    private fun go(next: State) {
        if (state == State.CALLING) call.finish()
        fight.reset()
        state = next
        since = System.currentTimeMillis()
        // Auto-Slayer starts the next quest by itself if it's on
        if (next == State.CALLING) call.start(AUTO_SLAYER_MS)
        ashyMessage(next.says)
        nebula(next == State.FARMING)
    }

    private fun nebula(on: Boolean) {
        if (nebulaOn == on) return
        nebulaOn = on
        mc.connection?.sendCommand(NEBULA)
    }

    private fun stop(why: String) {
        ashyMessage("Vampire Macro stopped: $why.")
        if (enabled) toggle()
        config?.save()
    }

    private const val BODY_MS = 3000L
    private const val AUTO_SLAYER_MS = 1500L
}
