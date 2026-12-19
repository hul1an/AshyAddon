package com.ashyaddon.features.slayer

import com.ashyaddon.Categories
import com.ashyaddon.events.ChatShownEvent
import com.ashyaddon.events.FrameEvent
import com.ashyaddon.events.MotionEvent
import com.ashyaddon.events.MoveInputEvent
import com.ashyaddon.events.TickStartEvent
import com.ashyaddon.events.WorldChangeEvent
import com.ashyaddon.utils.ScoreboardUtils
import com.ashyaddon.utils.SlayerBoss
import com.ashyaddon.utils.ashyMessage
import com.odtheking.odin.clickgui.settings.impl.ActionSetting
import com.odtheking.odin.clickgui.settings.impl.MapSetting
import com.odtheking.odin.clickgui.settings.impl.NumberSetting
import com.odtheking.odin.clickgui.settings.impl.SelectorSetting
import com.odtheking.odin.events.LevelEvent
import com.odtheking.odin.events.MessageEvent
import com.odtheking.odin.events.PacketEvent
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Module
import net.minecraft.client.player.LocalPlayer
import net.minecraft.network.Connection
import net.minecraft.network.protocol.game.ServerboundChatCommandPacket
import net.minecraft.network.protocol.game.ServerboundChatCommandSignedPacket
import net.minecraft.world.phys.Vec3

/** Nebula farms the vampires, we fight the boss and ring Maddox for the next one. */
object VampireMacro : Module(
    name = "(A) Vampire Macro",
    category = Categories.SLAYER,
    description = "Runs tier IV Vampire Slayer with Nebula."
) {
    private val cps by NumberSetting("CPS", 9.0, 4.0..11.5, 0.5, desc = "Clicks a second on the boss, its Clotgoyles and the Killer Spring.")
    private val aimSpeed by NumberSetting("Aim Speed", 40.0, 10.0..100.0, 5.0, desc = "How fast your aim turns onto the target. Lower is smoother.", unit = "%")
    private val slamLock by NumberSetting("Leave Skulls After", 2.2, 1.0..4.0, 0.1, desc = "How long to stand on the skulls once the boss is in the air. Too short and he follows you off them.", unit = "s")
    private val phaseSkip by NumberSetting("Phase Skip Threshold", 950.0, 0.0..1500.0, 50.0, desc = "Killer Springs and Clotgoyles that show up with the boss below this much health are ignored, to just finish him. 0 never ignores them.", unit = " HP")
    private val area by SelectorSetting("Boss Area", Area.ANYWHERE, desc = "Where to spawn the boss. Nebula is stopped about 2 kills early and the last vampires are killed there. Anywhere lets Nebula spawn it.")
    private val saveArea by ActionSetting("Save Area Here", desc = "Saves where you're standing as the Boss Area picked above.") { saveSpot() }
    private val spots by MapSetting("Boss Spots", mutableMapOf<String, List<Double>>())

    private enum class Area(private val label: String) {
        ANYWHERE("Anywhere"), BASEMENT("Basement"), TERRACE_1("Terrace 1"), TERRACE_2("Terrace 2");
        override fun toString() = label
    }

    private enum class State(val says: String) {
        STARTING(""),
        FARMING("Nebula is farming vampires."),
        SPAWNING("Almost there, spawning the boss in your area."),
        FIGHTING("Boss is up, fighting it."),
        CALLING("Calling Maddox.")
    }

    private const val NEBULA = "n macro Vampiric Melon Macro"

    private val fight = VampireFight({ cps }, { aimSpeed }, { slamLock }, { phaseSkip })
    private val call = MaddoxCall()
    private val progress = QuestProgress()
    private var state = State.STARTING
    private var since = 0L
    private var nebulaOn = false
    private var nebulaWanted = false
    private var nebulaArrived = false
    private var askedAt = 0L
    private var resendAt = 0L
    private var areaFailed = false
    private var areaReached = false
    private var questStarted = false
    private var noQuestTicks = 0
    private var bossId = -1
    private var guessId = -1
    private var guessTicks = 0
    private var link: Connection? = null

    init {
        on<TickStartEvent> {
            val self = mc.player ?: return@on
            link = self.connection.connection
            if (resendAt > 0 && System.currentTimeMillis() >= resendAt) {
                resendAt = 0
                nebula(nebulaWanted)
            }
            if (state == State.CALLING) {
                call.tick(self)?.let { stop(it) }
                return@on
            }
            if (mc.gui.screen() != null) return@on fight.letGo()
            val boss = ownBoss()
            when (state) {
                State.STARTING -> go(if (boss != null) State.FIGHTING else if (questMissing()) State.CALLING else State.FARMING)
                State.FARMING -> {
                    noQuestTicks = if (!questStarted && nebulaArrived && questMissing()) noQuestTicks + 1 else 0
                    // the last boss's body is still around for a moment
                    if (boss != null && System.currentTimeMillis() - since > BODY_MS) go(State.FIGHTING)
                    // the sidebar takes a moment to fill in after a trip
                    else if (noQuestTicks > SIDEBAR_TICKS) go(State.CALLING)
                    else if ((progress.killsLeft() ?: return@on) <= KILLS_LEFT && !areaFailed && spot() != null) go(State.SPAWNING)
                }
                State.SPAWNING -> {
                    val spot = spot()
                    if (boss != null) go(State.FIGHTING)
                    else if (spot == null || !areaReached && System.currentTimeMillis() - since > WALK_MS) {
                        areaFailed = true
                        ashyMessage("Couldn't get to your area, so Nebula will spawn this one.")
                        go(State.FARMING)
                    } else if (fight.hunt(self, spot)) areaReached = true
                }
                else -> fightTick(self, boss)
            }
        }
        on<MoveInputEvent> { mc.player?.let { fight.steer(it, input) } }
        on<FrameEvent> { mc.player?.let { fight.frame(it, partialTick) } }
        on<MotionEvent.Post> { mc.player?.let { fight.sentMotion(it) } }
        on<MessageEvent.Chat> {
            val line = message.trim()
            when {
                line.startsWith("SLAYER QUEST STARTED!") -> {
                    questStarted = true
                    areaFailed = false
                    go(State.FARMING)
                }
                // Nebula gets us out of jail, and the next quest is called in once it's back
                line.startsWith("SLAYER QUEST FAILED!") && state != State.CALLING -> {
                    questStarted = false
                    nebulaArrived = nebulaOn
                    go(State.FARMING)
                }
                state == State.FIGHTING && (line.startsWith("NICE! SLAYER BOSS SLAIN!") || line.startsWith("SLAYER QUEST COMPLETE!")) -> go(State.CALLING)
                // the sidebar can leave a quest out until its first kill
                state == State.CALLING && line.startsWith("You already have an active Slayer Quest!") -> {
                    questStarted = true
                    go(State.FARMING)
                }
                state == State.CALLING -> call.onChat(component)
            }
        }
        on<ChatShownEvent> {
            val line = message.trim()
            if (!line.startsWith("NebulaClient") || "Vampiric Melon Macro:" !in line) return@on
            when {
                // it's off and offering to travel; a second go inside 5 seconds takes it up
                "Toggle the macro again" in line || "Macro: Disabled" in line -> nebulaOn = false
                "Macro: Enabled" in line -> {
                    nebulaOn = true
                    nebulaArrived = true
                }
                else -> return@on
            }
            val now = System.currentTimeMillis()
            if (nebulaOn != nebulaWanted && now - askedAt < REPLY_MS) resendAt = now + RESEND_MS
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
            if (state != State.FARMING) return@on stop("you changed worlds")
            questStarted = false
            nebulaArrived = false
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
        nebulaArrived = false
        areaFailed = false
        fight.reset()
        if (area != Area.ANYWHERE && spot() == null) ashyMessage("$area isn't saved yet, so Nebula will spawn the boss. Stand there and press Save Area Here.")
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

    /** The boss with our name on it. A guess only counts once it's had time to show someone else's. */
    private fun ownBoss(): SlayerBoss.Sighting? {
        val bosses = SlayerBoss.sightings().filter { it.part() == SlayerBoss.Part.BLOODFIEND }
        bosses.firstOrNull { it.owned() }?.let { bossId = it.body().id }
        bosses.firstOrNull { it.body().id == bossId }?.let { return it }
        val guess = bosses.firstOrNull { it.mine() } ?: return null
        guessTicks = if (guess.body().id == guessId) guessTicks + 1 else 0
        guessId = guess.body().id
        return guess.takeIf { guessTicks >= GUESS_TICKS }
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
        areaReached = false
        // Auto-Slayer starts the next quest by itself if it's on
        if (next == State.CALLING) call.start(AUTO_SLAYER_MS)
        ashyMessage(next.says)
        nebula(next == State.FARMING)
    }

    private fun nebula(on: Boolean) {
        nebulaWanted = on
        if (nebulaOn == on) return
        nebulaOn = on
        askedAt = System.currentTimeMillis()
        mc.connection?.sendCommand(NEBULA)
    }

    private fun spot() = spots[area.name]?.let { (x, y, z) -> Vec3(x, y, z) }

    private fun saveSpot() {
        val at = mc.player?.position() ?: return
        if (area == Area.ANYWHERE) return ashyMessage("Pick a Boss Area first, then save it.")
        spots[area.name] = listOf(at.x, at.y, at.z)
        config?.save()
        ashyMessage("Saved $area at ${at.x.toInt()}, ${at.y.toInt()}, ${at.z.toInt()}.")
    }

    private fun stop(why: String) {
        ashyMessage("Vampire Macro stopped: $why.")
        if (enabled) toggle()
        config?.save()
    }

    private const val BODY_MS = 3000L
    private const val AUTO_SLAYER_MS = 1500L
    private const val RESEND_MS = 700L
    private const val REPLY_MS = 1000L
    private const val WALK_MS = 120_000L
    private const val KILLS_LEFT = 2.0
    private const val SIDEBAR_TICKS = 100
    private const val GUESS_TICKS = 40
}
