package com.ashyaddon.features.slayer

import com.ashyaddon.Categories
import com.ashyaddon.events.ChatShownEvent
import com.ashyaddon.events.FrameEvent
import com.ashyaddon.events.MotionEvent
import com.ashyaddon.events.MoveInputEvent
import com.ashyaddon.events.TickStartEvent
import com.ashyaddon.events.WorldChangeEvent
import com.ashyaddon.settings.ChoiceSetting
import com.ashyaddon.utils.ScoreboardUtils
import com.ashyaddon.utils.SlayerBoss
import com.ashyaddon.utils.ashyMessage
import com.odtheking.odin.clickgui.settings.RenderableSetting.Companion.withDependency
import com.odtheking.odin.clickgui.settings.impl.ActionSetting
import com.odtheking.odin.clickgui.settings.impl.BooleanSetting
import com.odtheking.odin.clickgui.settings.impl.MapSetting
import com.odtheking.odin.clickgui.settings.impl.NumberSetting
import com.odtheking.odin.clickgui.settings.impl.SelectorSetting
import com.odtheking.odin.clickgui.settings.impl.StringSetting
import com.odtheking.odin.events.LevelEvent
import com.odtheking.odin.events.MessageEvent
import com.odtheking.odin.events.PacketEvent
import com.odtheking.odin.events.core.on
import com.odtheking.odin.events.core.onReceive
import com.odtheking.odin.features.Module
import com.odtheking.odin.utils.noControlCodes
import com.odtheking.odin.utils.skyblock.Island
import com.odtheking.odin.utils.skyblock.LocationUtils
import net.minecraft.client.player.LocalPlayer
import net.minecraft.network.Connection
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket
import net.minecraft.network.protocol.game.ClientboundSoundEntityPacket
import net.minecraft.network.protocol.game.ClientboundSoundPacket
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket
import net.minecraft.network.protocol.game.ServerboundAttackPacket
import net.minecraft.network.protocol.game.ServerboundChatCommandPacket
import net.minecraft.network.protocol.game.ServerboundChatCommandSignedPacket
import net.minecraft.world.phys.Vec3

/** Nebula farms the vampires, we fight the boss and ring Maddox for the next one. */
object VampireMacro : Module(
    name = "(A) Vampire Macro",
    category = Categories.SLAYER,
    description = "Runs tier IV and V Vampire Slayer with Nebula."
) {
    private val tier by SelectorSetting("Boss Tier", Tier.IV, desc = "Which quest to start with Maddox.")
    private val cps by NumberSetting("CPS", 9.0, 4.0..11.5, 0.5, desc = "Clicks a second on the boss and its Clotgoyles. The Killer Spring gets both buttons as fast as a player can mash them, about 11 each.")
    private val aimSpeed by NumberSetting("Aim Speed", 40.0, 10.0..100.0, 5.0, desc = "How fast your aim turns onto the target. Lower is smoother.", unit = "%")
    private val phaseSkip by NumberSetting("Phase Skip Threshold", 950.0, 0.0..1500.0, 50.0, desc = "Killer Springs and Clotgoyles that show up with the boss below this much health are ignored, to just finish him. 0 never ignores them.", unit = " HP")
    private val autoHeal by BooleanSetting("Auto Heal", true, desc = "Eats a Healing Melon when you're low, or before a hit that would kill you. Turn off Nebula's.")
    private val healBelow by NumberSetting("Auto Heal Percentage", 55.0, 10.0..95.0, 5.0, desc = "Use a Healing Melon below this health percentage.", unit = "%").withDependency { autoHeal }
    private val autoIce by BooleanSetting("Auto Holy Ice", true, desc = "Times Holy Ice for Twinclaws, and shifts it to also cover Mania when one use can catch both. Turn off Nebula's.")
    private val iceLead by NumberSetting("Holy Ice Lead", 0.6, 0.3..1.0, 0.1, desc = "How long Holy Ice should already be up when a hit lands, with your ping counted in. Higher is safer against lag, lower leaves more room to cover Mania too.", unit = "s").withDependency { autoIce }
    private val autoMania by BooleanSetting("Auto Mania", true, desc = "Gets onto the safe ring where Twinclaws can't knock you off it, sidesteps them on the outer rings and lines them up with Blood Ichors. Turn off Nebula's.")
    private val autoImpel by BooleanSetting("Auto Impel", true, desc = "Does Impel's orders, and times jumps and sneaks around Twinclaws. Turn off Nebula's.")
    private val minRift by NumberSetting("Minimum Rift Time", 0.0, 0.0..30.0, 1.0, desc = "With less Rift time than this left at 2 kills to go, it swaps lobbies before spawning the boss. Coming back takes another Dimensional Infusion. 0 never swaps.", unit = "m")
    private val area by ChoiceSetting("Fight Area", FREE, "Where to spawn the boss. Nebula is stopped about 2 kills early and the last vampires are killed there. $FREE takes the nearest one without other players or their bosses in it, and tries another if no vampires show up for 30 seconds.") { listOf(FREE, NEBULA_SPOT) + spots.keys }
    private var areaName by StringSetting("Area Name", "", 24, desc = "What to call the area you're adding.", placeholder = "Basement")
    private val addArea by ActionSetting("Add Area Here", desc = "Saves where you're standing under the name above. The same name again moves it.") { addSpot() }
    private val removeArea by ActionSetting("Remove Picked Area", desc = "Deletes the area picked in Fight Area.") { removeSpot() }
    private val packetLog by BooleanSetting("Packet Log", false, desc = "Writes every boss fight to logs/ashyaddon in your game folder, for tuning the macro. Keeps the last 20.")
    private val stats = BossStats()
    private val hud by HUD("Boss Stats", "Boss kills and fails, kills per hour and how long the macro has been on.", example = { with(stats) { example() } }) {
        with(stats) { draw() }
    }.apply { value.enabled = true }
    private val spots by MapSetting("Boss Spots", mutableMapOf<String, List<Double>>())

    private enum class Tier(private val number: String) {
        IV("4"), V("5");
        override fun toString() = number
    }

    private enum class State(val says: String) {
        STARTING(""),
        FARMING("Nebula is farming vampires."),
        SWAPPING("Rift time is low, swapping lobbies before the boss."),
        SPAWNING("Almost there, spawning the boss in a fight area."),
        FIGHTING("Boss is up, fighting it."),
        CALLING("Calling Maddox.")
    }

    private const val FREE = "Any Free Area"
    private const val NEBULA_SPOT = "Nebula's Spot"
    private const val NEBULA = "n macro Vampiric Melon Macro"

    private val timers = BossTimers()
    private val survival = VampireSurvival(timers, { autoHeal }, { healBelow }, { autoIce }, { iceLead })
    private val fight = VampireFight(timers, { cps }, { aimSpeed }, { phaseSkip }, { autoMania }, { autoImpel }) { survival.busy }
    private val call = MaddoxCall { tier.name }
    private val progress = QuestProgress()
    private val picker = AreaPicker()
    private val riftTime = RiftTime()
    private var state = State.STARTING
    private var since = 0L
    private var nebulaOn = false
    private var nebulaWanted = false
    private var nebulaArrived = false
    private var askedAt = 0L
    private var resendAt = 0L
    private var areaReached = false
    private var walkingSince = 0L
    private var waitingSince = 0L
    private var swapped = false
    private var leftRift = false
    private var leaveTries = 0
    private var nextLeave = 0L
    private var restarting = false
    private var backTo = State.SPAWNING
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
            stats.begin()
            if (LocationUtils.isCurrentArea(Island.Rift)) survival.tick(self)
            survival.log(self)
            if (resendAt > 0 && System.currentTimeMillis() >= resendAt) {
                resendAt = 0
                nebula(nebulaWanted)
            }
            if (state == State.CALLING) {
                if (!survival.busy) call.tick(self)?.let { stop(it) }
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
                    else if ((progress.killsLeft() ?: return@on) <= KILLS_LEFT) {
                        if (!swapped && (riftTime.seconds ?: Int.MAX_VALUE) < minRift * 60) {
                            backTo = State.SPAWNING
                            restarting = false
                            go(State.SWAPPING)
                        } else if (picker.any(areas())) go(State.SPAWNING)
                    }
                }
                State.SWAPPING -> swapTick()
                State.SPAWNING -> {
                    if (boss != null) return@on go(State.FIGHTING)
                    val areas = areas()
                    val before = picker.current
                    val picked = picker.pick(self, areas)
                    if (picked != before) {
                        areaReached = false
                        walkingSince = System.currentTimeMillis()
                        if (picked != null) ashyMessage(when {
                            before == null -> "Going to $picked."
                            picker.resting(before) -> "No vampires at $before, going to $picked."
                            else -> "Someone's at $before, going to $picked."
                        })
                    }
                    if (picked == null) {
                        ashyMessage("Couldn't get to a fight area, so Nebula will spawn this one.")
                        go(State.FARMING)
                    } else if (!areaReached && System.currentTimeMillis() - walkingSince > WALK_MS) picker.fail(picked)
                    else {
                        val there = fight.hunt(self, areas.getValue(picked))
                        val now = System.currentTimeMillis()
                        if (there && !areaReached) {
                            areaReached = true
                            waitingSince = now
                        }
                        if (areaReached && now - maxOf(waitingSince, fight.lastPrey) > EMPTY_MS) {
                            picker.rest(picked)
                            waitingSince = now
                        }
                    }
                }
                else -> fightTick(self, boss)
            }
        }
        on<MoveInputEvent> { mc.player?.let { fight.steer(it, input) } }
        on<FrameEvent> { mc.player?.let { fight.frame(it, partialTick) } }
        on<MotionEvent.Post> { mc.player?.let { fight.sentMotion(it) } }
        on<MessageEvent.Chat> {
            val line = message.trim()
            mc.player?.let { survival.onChat(it, line) }
            if (state == State.FIGHTING && "from Stonewrath!" in line) mc.player?.let { fight.slammed(it) }
            when {
                line.startsWith("[Important] This server will restart soon") -> serverRestart()
                line.startsWith("SLAYER QUEST STARTED!") -> {
                    questStarted = true
                    swapped = false
                    picker.reset()
                    if (state != State.SWAPPING) go(State.FARMING)
                }
                // Nebula gets us out of jail, and the next quest is called in once it's back
                line.startsWith("SLAYER QUEST FAILED!") && state != State.CALLING -> {
                    stats.lost()
                    questStarted = false
                    swapped = false
                    nebulaArrived = nebulaOn
                    if (state == State.SWAPPING) backTo = State.FARMING else go(State.FARMING)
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
        onReceive<ClientboundSoundPacket> {
            val name = sound.value().location().path
            heard(name) { Vec3(x, y, z) }
            mc.execute { survival.hear(mc.player ?: return@execute, name, pitch, Vec3(x, y, z)) }
        }
        onReceive<ClientboundSoundEntityPacket> { heard(sound.value().location().path) { mc.level?.getEntity(id)?.position() } }
        onReceive<ClientboundSetEntityMotionPacket> {
            mc.execute {
                val self = mc.player ?: return@execute
                if (state == State.FIGHTING && id() == self.id) fight.knocked(self, movement())
            }
        }
        onReceive<ClientboundSystemChatPacket> {
            if (!overlay) return@onReceive
            val text = content.string.noControlCodes
            riftTime.onActionBar(text)
            survival.onActionBar(text)
        }
        on<PacketEvent.Receive> { FightLog.received(packet) }
        on<ChatShownEvent> {
            val line = message.trim()
            if (!line.startsWith("NebulaClient") || "Vampiric Melon Macro:" !in line) return@on
            when {
                // it's off and offering to travel; a second go inside 5 seconds takes it up
                "Toggle the macro again" in line || "Macro: Disabled" in line -> nebulaOn = false
                "Macro: Enabled" in line -> {
                    nebulaOn = true
                    nebulaArrived = true
                    // it only says this once it's back at the vampires, and it must not get to kill any
                    if (state == State.SWAPPING && leftRift) mc.schedule { if (state == State.SWAPPING) swapDone() }
                }
                else -> return@on
            }
            val now = System.currentTimeMillis()
            if (nebulaOn != nebulaWanted && now - askedAt < REPLY_MS) resendAt = now + RESEND_MS
        }
        on<PacketEvent.Send> {
            FightLog.sent(packet)
            survival.sawPacket(packet)
            (packet as? ServerboundAttackPacket)?.let { fight.attacked(it.entityId()) }
            val command = (packet as? ServerboundChatCommandPacket)?.command() ?: (packet as? ServerboundChatCommandSignedPacket)?.command()
            if (command == NEBULA) {
                // Nebula takes its command before it gets this far; Hypixel must never see it
                cancel()
                nebulaOn = false
                stop("Nebula didn't take its command, so it was blocked from going to Hypixel")
            } else if (state == State.CALLING) call.sawPacket(packet)
        }
        on<WorldChangeEvent> {
            riftTime.reset()
            survival.reset()
            if (state == State.SWAPPING) {
                if (!leftRift) nextLeave = System.currentTimeMillis() + LOAD_MS
                leftRift = true
                return@on
            }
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
        stats.reset()
        state = State.STARTING
        nebulaOn = false
        resendAt = 0
        questStarted = false
        nebulaArrived = false
        swapped = false
        picker.reset()
        fight.reset()
    }

    override fun onDisable() {
        if (state == State.CALLING) call.finish()
        fight.reset()
        survival.reset()
        FightLog.stop("macro off")
        nebula(false)
        state = State.STARTING
        super.onDisable()
    }

    private fun heard(sound: String, from: () -> Vec3?) {
        if (state != State.FIGHTING) return
        mc.execute { fight.hear(mc.player ?: return@execute, sound, from() ?: return@execute) }
    }

    /** Hypixel takes the boss away but keeps the quest, so it can be spawned again in another lobby. */
    private fun serverRestart() {
        // on the way to the vampires Nebula is leaving this server anyway
        if (!LocationUtils.isCurrentArea(Island.Rift)) return
        restarting = true
        if (state == State.SWAPPING && !leftRift) return
        if (state != State.SWAPPING) backTo = if (state == State.SPAWNING || state == State.FIGHTING) State.SPAWNING else State.FARMING
        // the last quest is done and the next one might not get called in before we leave
        if (state == State.CALLING) questStarted = false
        go(State.SWAPPING, "This server is restarting, swapping lobbies.")
    }

    /** Out to the hub, then Nebula takes us back into a fresh Rift. */
    private fun swapTick() {
        val now = System.currentTimeMillis()
        if (now - since > SWAP_MS) return stop("Nebula didn't get back to the vampires after swapping lobbies")
        if (now < nextLeave) return
        if (leftRift) {
            // once; from here its replies decide when to send it again
            nextLeave = Long.MAX_VALUE
            return nebula(true)
        }
        if (!restarting && leaveTries++ == LEAVE_TRIES) {
            ashyMessage("Couldn't leave the Rift, so the boss is spawned in this lobby.")
            return swapDone()
        }
        nextLeave = now + LEAVE_MS
        mc.connection?.sendCommand("hub")
    }

    private fun swapDone() {
        swapped = true
        picker.newLobby()
        go(if (backTo == State.SPAWNING && picker.any(areas())) State.SPAWNING else State.FARMING)
    }

    private fun fightTick(self: LocalPlayer, boss: SlayerBoss.Sighting?) {
        if (boss == null && ScoreboardUtils.contains("boss slain")) go(State.CALLING)
        else fight.tick(self, boss)
    }

    /** The boss with our name on it. A guess only counts once it's had time to show someone else's. */
    private fun ownBoss(): SlayerBoss.Sighting? {
        val bosses = SlayerBoss.sightings().filter { it.part() == SlayerBoss.Part.BLOODFIEND }
        bosses.firstOrNull { it.owned() }?.let { bossId = it.body().id }
        bosses.firstOrNull { it.body().id == bossId }?.let {
            guessTicks = 0
            return it
        }
        val guess = bosses.firstOrNull { it.mine() } ?: return null
        guessTicks = if (guess.body().id == guessId) guessTicks + 1 else 0
        guessId = guess.body().id
        return guess.takeIf { guessTicks >= GUESS_TICKS }
    }

    /** We're at the vampires without a quest to kill them for. */
    private fun questMissing() = ScoreboardUtils.contains("stillgore") && (!ScoreboardUtils.contains("bloodfiend") || ScoreboardUtils.contains("boss slain"))

    private fun go(next: State, says: String = next.says) {
        if (state == State.CALLING) call.finish()
        if (state == State.FIGHTING && next == State.CALLING) stats.won()
        fight.reset()
        if (next != State.FIGHTING) FightLog.stop(next.name) else if (packetLog) FightLog.start()
        state = next
        since = System.currentTimeMillis()
        walkingSince = since
        resendAt = 0
        noQuestTicks = 0
        areaReached = false
        leftRift = false
        leaveTries = 0
        // Nebula has to be off before we leave
        nextLeave = since + NEBULA_OFF_MS
        // Auto-Slayer starts the next quest by itself if it's on
        if (next == State.CALLING) call.start(AUTO_SLAYER_MS)
        ashyMessage(says)
        nebula(next == State.FARMING)
    }

    private fun nebula(on: Boolean) {
        nebulaWanted = on
        if (nebulaOn == on) return
        nebulaOn = on
        askedAt = System.currentTimeMillis()
        mc.connection?.sendCommand(NEBULA)
    }

    private fun areas(): Map<String, Vec3> {
        val names = when (val picked = area) {
            FREE -> spots.keys
            NEBULA_SPOT -> emptySet()
            else -> setOf(picked)
        }
        return names.associateWith { name -> spots.getValue(name).let { (x, y, z) -> Vec3(x, y, z) } }
    }

    private fun addSpot() {
        val at = mc.player?.position() ?: return
        val name = areaName.trim()
        if (name.isEmpty() || name == FREE || name == NEBULA_SPOT) return ashyMessage("Type an Area Name first, then add it.")
        spots[name] = listOf(at.x, at.y, at.z)
        areaName = ""
        config?.save()
        ashyMessage("Added $name at ${at.x.toInt()}, ${at.y.toInt()}, ${at.z.toInt()}.")
    }

    private fun removeSpot() {
        val name = area
        if (spots.remove(name) == null) return ashyMessage("Pick an area in Fight Area first, then remove it.")
        config?.save()
        ashyMessage("Removed $name.")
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
    private const val EMPTY_MS = 30_000L
    private const val NEBULA_OFF_MS = 1000L
    private const val LEAVE_MS = 8000L
    private const val LEAVE_TRIES = 3
    private const val LOAD_MS = 4000L
    private const val SWAP_MS = 180_000L
    private const val KILLS_LEFT = 2.0
    private const val SIDEBAR_TICKS = 100
    private const val GUESS_TICKS = 40
}
