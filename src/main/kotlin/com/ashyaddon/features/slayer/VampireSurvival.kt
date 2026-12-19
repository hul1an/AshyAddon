package com.ashyaddon.features.slayer

import com.ashyaddon.utils.ashyMessage
import com.odtheking.odin.OdinMod.mc
import com.odtheking.odin.utils.ServerUtils
import com.odtheking.odin.utils.itemId
import net.minecraft.client.player.LocalPlayer
import net.minecraft.world.entity.decoration.ArmorStand
import net.minecraft.world.phys.EntityHitResult
import net.minecraft.world.phys.Vec3
import kotlin.math.max

/** Healing Melon and Holy Ice, decided in one place so they take turns. */
internal class VampireSurvival(
    private val autoHeal: () -> Boolean,
    private val healBelow: () -> Double,
    private val autoIce: () -> Boolean,
    private val iceLead: () -> Double
) {
    private enum class Item { MELON, ICE }

    private val timers = BossTimers()
    private val use = ItemUse()
    private var using = Item.MELON
    private var lastUse = 0L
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

    // Odin measures the ping; half a server tick goes on top
    private val lag get() = (if (ServerUtils.averagePing > 0) ServerUtils.averagePing else 100).coerceAtMost(500) + 25L

    fun sawPacket(packet: Any) {
        if (use.sawPacket(packet)) used(System.currentTimeMillis())
    }

    fun onActionBar(text: String) {
        MANA.find(text)?.let { mana = it.groupValues[1].replace(",", "").toInt() }
    }

    fun hear(self: LocalPlayer, sound: String, pitch: Float, from: Vec3) {
        if (sound == "entity.generic.drink" && pitch in 1.75f..1.85f && from.distanceTo(self.position()) < HEAR) splashed(System.currentTimeMillis())
    }

    fun onChat(self: LocalPlayer, line: String) {
        val now = System.currentTimeMillis()
        TOOK.find(line)?.let { hit ->
            val (hearts, iced, what) = hit.destructured
            if (iced.isEmpty()) FightLog.say("[Vampire Survival] $what hit without ice: ${timers.state(self, now)}, ice ready in ${max(0L, iceReadyAt - now)}ms, ${health(self)}")
            timers.tookHit(hearts.toDouble(), what, now)
        }
        if (now - lastUse > REPLY_MS) return
        ON_COOLDOWN.find(line)?.let { onCooldown(it.groupValues[1].toLong() * 1000, now) }
        if ("enough mana" in line.lowercase()) refused(now + NO_MANA_MS)
    }

    /** One click can reach the server twice, and the second one gets this with the whole cooldown still to go. */
    private fun onCooldown(left: Long, now: Long) {
        if (using != Item.ICE || left >= FULL_COOLDOWN_MS) return
        refused(now + left)
        // so it was used before our click, and may still be up
        iceUpAt = now - (FULL_COOLDOWN_MS - left)
    }

    fun log(self: LocalPlayer) = FightLog.tick(self, timers, mana, lag)

    fun reset() {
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

    fun tick(self: LocalPlayer) {
        val now = System.currentTimeMillis()
        timers.tick(self, now)
        use.tick(self)
        if (iceUnheard in 1..now) {
            // it never went off, so it can go again right away
            iceUnheard = 0
            iceUpAt = 0
            iceReadyAt = now
            FightLog.say("[Vampire Survival] didn't hear the ice, trying again")
        }
        if (use.busy || !free(self, now)) return

        val hits = timers.hits(self, now, lag)
        val hearts = (self.health + self.absorptionAmount) / 2.0
        val iceSlot = if (autoIce() && timers.fighting) slotOf(self, setOf(ICE)) else null
        if (autoIce() && timers.fighting && iceSlot == null && !toldNoIce) {
            toldNoIce = true
            ashyMessage("Auto Holy Ice needs Holy Ice in your hotbar.")
        }
        val canIce = iceSlot != null && has(ICE_MANA)
        val iceIn = if (canIce) IcePlan.wait(hits.filter { !iced(it) }, hearts, now + 50 + lag, iceReadyAt - now, iceLead()) else null

        val soon = hits.filter { it.at - now < SOON_MS && it.chance >= LIKELY }
        val drain = if (timers.fighting) DRAIN else 0.0
        val iceCatches = iceIn != null && iceIn < SOON_MS
        val coming = drain + soon.sumOf { if (iceCatches || iced(it)) it.hearts * ICED else it.hearts }
        val deadly = hearts <= coming
        val melon = if (autoHeal()) melon(self, now, hearts, deadly) else null

        // when even the ice wouldn't keep us up, the melon goes first and the ice right after
        if (melon != null && deadly) start(self, melon, Item.MELON, "deadly", hits, now)
        else if (iceIn == 0L && iceSlot != null) start(self, iceSlot, Item.ICE, "planned", hits, now)
        else if (melon != null && (iceIn == null || iceIn > TURN_MS)) start(self, melon, Item.MELON, "low", hits, now)
    }

    /** The melon's slot if it's time for one. */
    private fun melon(self: LocalPlayer, now: Long, hearts: Double, deadly: Boolean): Int? {
        val max = self.maxHealth / 2.0
        val low = hearts / max * 100 < healBelow()
        if (now < healReadyAt || !low && (!deadly || max - hearts < MIN_HEAL)) return null
        // leave enough for the next ice unless this can't wait
        if (!has(if (deadly || !autoIce() || !timers.fighting) MELON_MANA else MELON_MANA + ICE_MANA)) return null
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
        FightLog.say("[Vampire Survival] $item, $why: ${health(self)}, mana $mana, lag $lag; $coming")
    }

    private fun used(now: Long) {
        lastUse = now
        if (using == Item.ICE) {
            mana = mana?.minus(ICE_MANA)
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
        iceHeard = true
        // it can sound more than once
        if (iceUnheard == 0L && now < iceUpAt + IcePlan.LASTS_MS) return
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

    private companion object {
        const val ICE = "HOLY_ICE"
        // hearts they heal, best first
        val MELONS = mapOf("LUSCIOUS_HEALING_MELON" to 12.0, "JUICY_HEALING_MELON" to 9.0, "HEALING_MELON" to 7.0)
        val STAKES = setOf("SHARP_STEAK_STAKE", "STEAK_STAKE")
        val TOOK = Regex("^Took ([\\d.]+)❤ (\\(ICED\\) )?from (.+?)!")
        val ON_COOLDOWN = Regex("^This ability is on cooldown for (\\d+)s")
        val MANA = Regex("([\\d,]+)/[\\d,]+\\S* Mana")
        const val ICE_MANA = 20
        const val MELON_MANA = 50
        // what's left of a hit through the ice
        const val ICED = 0.2
        // his passive damage until the next chance to heal
        const val DRAIN = 1.5
        const val SOON_MS = 1200L
        const val MIN_HEAL = 2.0
        const val LIKELY = 0.3
        // a melon there and back, plus a little
        const val TURN_MS = 250L
        const val SETTLE_MS = 600L
        const val UNHEARD_MS = 400L
        // it sounds where the server had us, and we keep running
        const val HEAR = 6.0
        const val REPLY_MS = 1000L
        const val FULL_COOLDOWN_MS = 4000L
        const val NO_MANA_MS = 1000L
        const val STRAY_MS = 1000L
        const val OFF_TICKS = 5
    }
}
