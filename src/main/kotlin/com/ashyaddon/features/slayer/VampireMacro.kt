package com.ashyaddon.features.slayer

import com.ashyaddon.Categories
import com.ashyaddon.events.ChatShownEvent
import com.ashyaddon.events.MotionEvent
import com.ashyaddon.events.MoveInputEvent
import com.ashyaddon.events.TickStartEvent
import com.ashyaddon.events.WorldChangeEvent
import com.ashyaddon.utils.ScoreboardUtils
import com.ashyaddon.utils.SlayerBoss
import com.ashyaddon.utils.ashyMessage
import com.odtheking.odin.clickgui.settings.impl.NumberSetting
import com.odtheking.odin.events.LevelEvent
import com.odtheking.odin.events.MessageEvent
import com.odtheking.odin.events.PacketEvent
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Module
import net.minecraft.client.player.LocalPlayer
import net.minecraft.network.Connection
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
    private val slamLock by NumberSetting("Leave Skulls After", 2.2, 1.0..4.0, 0.1, desc = "How long to stand on the skulls once the boss is in the air. Too short and he follows you off them.", unit = "s")

    private enum class State(val says: String) {
        STARTING(""),
        FARMING("Nebula is farming vampires."),
        FIGHTING("Boss is up, fighting it."),
        CALLING("Calling Maddox.")
    }

    private const val NEBULA = "n macro Vampiric Melon Macro"

    private val fight = VampireFight({ cps }, { aimSpeed }, { slamLock })
    private val call = MaddoxCall()
    private var state = State.STARTING
    private var since = 0L
    private var nebulaOn = false
    private var resendAt = 0L
    private var questStarted = false
    private var noQuestTicks = 0
    private var link: Connection? = null

    init {
        on<TickStartEvent> {
            val self = mc.player ?: return@on
            link = self.connection.connection
            if (resendAt > 0 && System.currentTimeMillis() >= resendAt) {
                resendAt = 0
                nebula(true)
            }
            if (state == State.CALLING) {
                call.tick(self)?.let { stop(it) }
                return@on
            }
            if (mc.gui.screen() != null) return@on fight.letGo()
            val boss = SlayerBoss.sightings().firstOrNull { it.part() == SlayerBoss.Part.BLOODFIEND && it.mine() }
            when (state) {
                State.STARTING -> go(if (boss != null) State.FIGHTING else if (questMissing()) State.CALLING else State.FARMING)
                State.FARMING -> {
                    noQuestTicks = if (!questStarted && questMissing()) noQuestTicks + 1 else 0
                    // the last boss's body is still around for a moment
                    if (boss != null && System.currentTimeMillis() - since > BODY_MS) go(State.FIGHTING)
                    // the sidebar takes a moment to fill in after a trip
                    else if (noQuestTicks > SIDEBAR_TICKS) go(State.CALLING)
                }
                else -> fightTick(self, boss)
            }
        }
        on<MoveInputEvent> { mc.player?.let { fight.steer(it, input) } }
        on<MotionEvent.Post> { mc.player?.let { fight.sentMotion(it) } }
        on<MessageEvent.Chat> {
            val line = message.trim()
            when {
                line.startsWith("SLAYER QUEST STARTED!") -> {
                    questStarted = true
                    go(State.FARMING)
                }
                line.startsWith("SLAYER QUEST FAILED!") -> stop("the quest failed")
                state == State.FIGHTING && (line.startsWith("NICE! SLAYER BOSS SLAIN!") || line.startsWith("SLAYER QUEST COMPLETE!")) -> go(State.CALLING)
                state == State.CALLING -> call.onChat(component)
            }
        }
        on<ChatShownEvent> {
            // Nebula is off and offering to travel; a second go inside 5 seconds takes it up
            if (state == State.FARMING && message.trim().startsWith("NebulaClient") && "Toggle the macro again" in message) {
                nebulaOn = false
                resendAt = System.currentTimeMillis() + RESEND_MS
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
            // Nebula changes worlds itself on its way to the vampires
            if (state == State.FARMING) questStarted = false else stop("you changed worlds")
        }
        on<LevelEvent.Unload> {
            // switching servers can end up here too, with the connection still open
            mc.schedule {
                if (link?.isConnected == true) return@schedule
                nebulaOn = false
                stop("you disconnected")
            }
        }
    }

    override fun onEnable() {
        super.onEnable()
        state = State.STARTING
        nebulaOn = false
        resendAt = 0
        questStarted = false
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

    /** We're at the vampires without a quest to kill them for. */
    private fun questMissing() = ScoreboardUtils.contains("stillgore") && (!ScoreboardUtils.contains("bloodfiend") || ScoreboardUtils.contains("boss slain"))

    private fun go(next: State) {
        if (state == State.CALLING) call.finish()
        fight.reset()
        state = next
        since = System.currentTimeMillis()
        resendAt = 0
        noQuestTicks = 0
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
    private const val RESEND_MS = 700L
    private const val SIDEBAR_TICKS = 100
}
