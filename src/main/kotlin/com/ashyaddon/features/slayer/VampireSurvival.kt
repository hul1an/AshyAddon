package com.ashyaddon.features.slayer

import com.ashyaddon.Categories
import com.ashyaddon.events.TickStartEvent
import com.ashyaddon.events.WorldChangeEvent
import com.ashyaddon.utils.ashyMessage
import com.odtheking.odin.OdinMod
import com.odtheking.odin.clickgui.settings.RenderableSetting.Companion.withDependency
import com.odtheking.odin.clickgui.settings.impl.BooleanSetting
import com.odtheking.odin.clickgui.settings.impl.NumberSetting
import com.odtheking.odin.events.MessageEvent
import com.odtheking.odin.events.PacketEvent
import com.odtheking.odin.events.core.on
import com.odtheking.odin.events.core.onReceive
import com.odtheking.odin.features.Module
import com.odtheking.odin.utils.itemId
import com.odtheking.odin.utils.noControlCodes
import com.odtheking.odin.utils.skyblock.Island
import com.odtheking.odin.utils.skyblock.LocationUtils
import net.minecraft.client.player.LocalPlayer
import net.minecraft.network.protocol.game.ClientboundSoundPacket
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket
import net.minecraft.world.entity.decoration.ArmorStand
import net.minecraft.world.phys.EntityHitResult
import net.minecraft.world.phys.Vec3
import kotlin.math.max

/** Healing Melon and Holy Ice, decided in one place so they take turns. */
object VampireSurvival : Module(
    name = "(A) Vampire Survival",
    category = Categories.SLAYER,
    description = "Heals and uses Holy Ice in the Rift. Turn off Nebula's Auto Heal and Auto Holy Ice, or both will swap items."
) {
    private val autoHeal by BooleanSetting("Auto Heal", true, desc = "Eats a Healing Melon when you're low, or before a hit that would kill you.")
    private val healBelow by NumberSetting("Auto Heal Percentage", 55.0, 10.0..95.0, 5.0, desc = "Use a Healing Melon below this health percentage.", unit = "%").withDependency { autoHeal }
    private val autoIce by BooleanSetting("Auto Holy Ice", true, desc = "Times Holy Ice for Twinclaws, and shifts it to also cover Mania when one use can catch both.")
    private val iceLead by NumberSetting("Holy Ice Lead", 0.6, 0.3..1.0, 0.1, desc = "How long Holy Ice should already be up when a hit lands, with your ping counted in. Higher is safer on a laggy connection.", unit = "s").withDependency { autoIce }

    private const val ICE = "HOLY_ICE"
    // hearts they heal, best first
    private val MELONS = mapOf("LUSCIOUS_HEALING_MELON" to 12.0, "JUICY_HEALING_MELON" to 9.0, "HEALING_MELON" to 7.0)
    private val STAKES = setOf("SHARP_STEAK_STAKE", "STEAK_STAKE")
    private val TOOK = Regex("^Took ([\\d.]+)❤ (\\(ICED\\) )?from (.+?)!")
    private val ON_COOLDOWN = Regex("^This ability is on cooldown for (\\d+)s")
    private val MANA = Regex("([\\d,]+)/[\\d,]+\\S* Mana")

    private enum class Item { MELON, ICE }

    private val timers = BossTimers()
    private val use = ItemUse()
    private var using = Item.MELON
    private var lastUse = 0L
    // from a click to seeing what it did, learned from the sound of our own ice
    private var lag = 125L
    private var iceUpAt = 0L
    private var iceReadyAt = 0L
    private var iceUnheard = 0L
    // only trust a missing sound once it has been heard
    private var iceHeard = false
    private var healReadyAt = 0L
    private var weapon = 0
    private var offWeapon = 0
    private var toldNoIce = false
    private var toldNoMelon = false
    @Volatile private var mana: Int? = null

    /** Something other than the weapon is in our hand, so don't click. */
    val busy get() = use.busy

    init {
        // ahead of the macro, so it sees a swap on the tick it starts
        on<TickStartEvent>(priority = 10) {
            val self = mc.player ?: return@on
            if (!LocationUtils.isCurrentArea(Island.Rift)) return@on
            tick(self, System.currentTimeMillis())
        }
        on<PacketEvent.Send> { use.sawPacket(packet) }
        onReceive<ClientboundSystemChatPacket> {
            if (overlay) MANA.find(content.string.noControlCodes)?.let { mana = it.groupValues[1].replace(",", "").toInt() }
        }
        onReceive<ClientboundSoundPacket> {
            if (sound.value().location().path != "entity.generic.drink" || pitch !in 1.75f..1.85f) return@onReceive
            val at = Vec3(x, y, z)
            mc.execute { if (at.distanceTo(mc.player?.position() ?: return@execute) < 3.0) splashed(System.currentTimeMillis()) }
        }
        on<MessageEvent.Chat> {
            val line = message.trim()
            val now = System.currentTimeMillis()
            TOOK.find(line)?.let { hit ->
                val self = mc.player ?: return@on
                val (hearts, iced, what) = hit.destructured
                if (iced.isEmpty()) OdinMod.logger.info("[Vampire Survival] $what hit without ice: ${timers.state(self, now)}, ice ready in ${max(0L, iceReadyAt - now)}ms, ${health(self)}")
                timers.tookHit(hearts.toDouble(), what, now)
            }
            if (now - lastUse > REPLY_MS) return@on
            val seconds = ON_COOLDOWN.find(line)?.groupValues?.get(1)?.toLong()
            if (seconds != null) refused(now + seconds * 1000)
            else if ("enough mana" in line.lowercase()) refused(now + NO_MANA_MS)
        }
        on<WorldChangeEvent> { reset() }
    }

    override fun onDisable() {
        reset()
        super.onDisable()
    }

    private fun reset() {
        use.cancel()
        timers.reset()
        mana = null
        iceUpAt = 0
        iceReadyAt = 0
        iceUnheard = 0
        healReadyAt = 0
        toldNoIce = false
        toldNoMelon = false
    }

    private fun tick(self: LocalPlayer, now: Long) {
        timers.tick(self, now)
        // the click went out last tick
        if (use.tick(self)) used(now - 50)
        if (iceUnheard in 1..now) {
            // it never went off, so it can go again right away
            iceUnheard = 0
            iceUpAt = 0
            iceReadyAt = now
            OdinMod.logger.info("[Vampire Survival] didn't hear the ice, trying again")
        }
        if (use.busy || !free(self, now)) return

        val hits = timers.hits(self, now, lag)
        val hearts = (self.health + self.absorptionAmount) / 2.0
        val iceSlot = if (autoIce && timers.fighting) slotOf(self, setOf(ICE)) else null
        if (autoIce && timers.fighting && iceSlot == null && !toldNoIce) {
            toldNoIce = true
            ashyMessage("Auto Holy Ice needs Holy Ice in your hotbar.")
        }
        val canIce = iceSlot != null && has(ICE_MANA)
        val iceIn = if (canIce) IcePlan.wait(hits.filter { !iced(it) }, hearts, now + 50 + lag, iceReadyAt - now, iceLead) else null

        val soon = hits.filter { it.at - now < SOON_MS && it.chance >= LIKELY }
        val drain = if (timers.fighting) DRAIN else 0.0
        val iceCatches = iceIn != null && iceIn < SOON_MS
        val coming = drain + soon.sumOf { if (iceCatches || iced(it)) it.hearts * ICED else it.hearts }
        val deadly = hearts <= coming
        val melon = if (autoHeal) melon(self, now, hearts, deadly) else null

        // when even the ice wouldn't keep us up, the melon goes first and the ice right after
        if (melon != null && deadly) start(self, melon, Item.MELON, "deadly", hits, now)
        else if (iceIn == 0L && iceSlot != null) start(self, iceSlot, Item.ICE, "planned", hits, now)
        else if (melon != null && (iceIn == null || iceIn > TURN_MS)) start(self, melon, Item.MELON, "low", hits, now)
    }

    /** The melon's slot if it's time for one. */
    private fun melon(self: LocalPlayer, now: Long, hearts: Double, deadly: Boolean): Int? {
        val max = self.maxHealth / 2.0
        val low = hearts / max * 100 < healBelow
        if (now < healReadyAt || !low && (!deadly || max - hearts < MIN_HEAL)) return null
        // leave enough for the next ice unless this can't wait
        if (!has(if (deadly || !autoIce || !timers.fighting) MELON_MANA else MELON_MANA + ICE_MANA)) return null
        val slot = MELONS.keys.firstNotNullOfOrNull { slotOf(self, setOf(it)) }
        if (slot == null && !toldNoMelon) {
            toldNoMelon = true
            ashyMessage("Auto Heal needs a Healing Melon in your hotbar.")
        }
        return slot
    }

    /** Whether a swap can start now; remembers the weapon to come back to. */
    private fun free(self: LocalPlayer, now: Long): Boolean {
        val inventory = self.inventory
        val held = inventory.selectedItem.itemId
        if (held == ICE || held in MELONS) {
            // another mod that swapped in the middle of ours can put us back on the item
            if (now - lastUse < STRAY_MS && inventory.selectedSlot != weapon) {
                inventory.selectedSlot = weapon
                return false
            }
        }
        // Nebula's stake swap takes a moment and goes back by itself
        if (held == ICE || held in MELONS || held in STAKES) {
            if (++offWeapon <= OFF_TICKS) return false
        } else {
            offWeapon = 0
            weapon = inventory.selectedSlot
        }
        // a click on an armor stand, like the Killer Spring, never gets to the item
        return mc.gui.screen() == null && !mc.options.keyUse.isDown && (mc.hitResult as? EntityHitResult)?.entity !is ArmorStand
    }

    private fun start(self: LocalPlayer, slot: Int, item: Item, why: String, hits: List<Hit>, now: Long) {
        using = item
        use.start(self, slot, weapon)
        val coming = hits.filter { it.at - now < 2500 }.sortedBy { it.at }.joinToString { "${it.what} in ${it.at - now}ms, ${(it.chance * 100).toInt()}%" }
        OdinMod.logger.info("[Vampire Survival] $item, $why: ${health(self)}, mana $mana, lag $lag; $coming")
    }

    private fun used(now: Long) {
        lastUse = now
        if (using == Item.ICE) {
            mana = mana?.minus(ICE_MANA)
            // on a fast connection its sound is already here
            if (iceUpAt >= now) return
            iceUpAt = now + lag
            iceReadyAt = now + IcePlan.COOLDOWN_MS
            if (iceHeard) iceUnheard = now + lag + UNHEARD_MS
        } else {
            // until the new health is in
            healReadyAt = now + lag + SETTLE_MS
            mana = mana?.minus(MELON_MANA)
        }
    }

    /** The sound of Holy Ice going off on us, from our click or anyone else's. */
    private fun splashed(now: Long) {
        val took = now - lastUse
        if (using == Item.ICE && took < MAX_LAG_MS) lag += (took - lag) / 3
        iceHeard = true
        iceUnheard = 0
        iceUpAt = now
        iceReadyAt = now - lag + IcePlan.COOLDOWN_MS
    }

    private fun refused(until: Long) {
        if (using == Item.ICE) {
            iceUnheard = 0
            iceUpAt = 0
            iceReadyAt = until
        } else healReadyAt = until
    }

    private fun iced(hit: Hit) = hit.at in iceUpAt..iceUpAt + IcePlan.LASTS_MS - 100

    private fun has(cost: Int) = (mana ?: Int.MAX_VALUE) >= cost

    private fun slotOf(self: LocalPlayer, ids: Set<String>) = (0..8).firstOrNull { self.inventory.getItem(it).itemId in ids }

    private fun health(self: LocalPlayer) = "%.1f/%.1f hearts".format(self.health / 2, self.maxHealth / 2)

    private const val ICE_MANA = 20
    private const val MELON_MANA = 50
    // what's left of a hit through the ice
    private const val ICED = 0.2
    // his passive damage until the next chance to heal
    private const val DRAIN = 1.5
    private const val SOON_MS = 1200L
    private const val MIN_HEAL = 2.0
    private const val LIKELY = 0.3
    private const val MAX_LAG_MS = 800L
    // a melon there and back, plus a little
    private const val TURN_MS = 250L
    private const val SETTLE_MS = 600L
    private const val UNHEARD_MS = 400L
    private const val REPLY_MS = 1000L
    private const val NO_MANA_MS = 1000L
    private const val STRAY_MS = 1000L
    private const val OFF_TICKS = 5
}
