package com.ashyaddon.features.slayer

import com.ashyaddon.utils.AbilityPress
import com.ashyaddon.utils.Hotbar
import com.ashyaddon.utils.ItemTags
import com.ashyaddon.utils.KeyState
import com.ashyaddon.utils.RotationUtils
import com.ashyaddon.utils.SilentAim
import com.ashyaddon.utils.SlayerBoss
import com.odtheking.odin.OdinMod.mc
import net.minecraft.client.player.LocalPlayer
import net.minecraft.core.component.DataComponents
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.monster.Guardian
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.item.ItemStack
import net.minecraft.world.phys.Vec3

private fun handFree(self: LocalPlayer?) = self != null && mc.gameMode != null && mc.gui.screen() == null && self.isAlive

/** Drops a deployable from the hotbar at the start of each of our bosses, then swaps back. */
internal class AutoOrb(private val on: () -> Boolean, private val id: () -> String) {
    private enum class Step { IDLE, SWAP, PRESS, RESTORE }

    private val clicker = AbilityPress()
    private var step = Step.IDLE
    private var sawFight = 0L
    private var spent = false
    private var opener = false
    private var orbSlot = -1
    private var returnTo = -1
    private var owedReturn = -1
    private var armedTick = Long.MIN_VALUE
    private var swappedTick = Long.MIN_VALUE
    private var pressedTick = Long.MIN_VALUE

    fun busy() = step != Step.IDLE
    fun sawPacket(packet: Any) = clicker.sawPacket(packet)

    fun reset() {
        clicker.reset()
        step = Step.IDLE
        sawFight = 0
        spent = false
        orbSlot = -1
        returnTo = -1
        owedReturn = -1
    }

    fun tick() {
        clicker.beginTick()
        track()
        val self = mc.player
        val free = handFree(self)
        if (!on() || !free) {
            abandon()
            if (free && owedReturn >= 0) payBack(self!!)
            return
        }
        self!!
        if (step == Step.IDLE && owedReturn >= 0 && (spent || !opener)) return payBack(self)
        if (step == Step.IDLE && !begin(self)) return
        if (clicker.tick - armedTick > DEADLINE_TICKS) {
            if (returnTo >= 0 && returnTo != orbSlot) owedReturn = returnTo
            return finish()
        }
        val inventory = self.inventory
        when (step) {
            Step.SWAP -> if (inventory.selectedSlot != orbSlot) {
                inventory.selectedSlot = orbSlot
                swappedTick = clicker.tick
            } else if (clicker.tick > swappedTick) step = Step.PRESS
            Step.PRESS -> if (inventory.selectedSlot != orbSlot) step = Step.SWAP
            else if (clicker.click()) {
                pressedTick = clicker.tick
                step = Step.RESTORE
            }
            Step.RESTORE -> if (clicker.tick > pressedTick) {
                if (returnTo != orbSlot && inventory.selectedSlot == orbSlot) inventory.selectedSlot = returnTo
                finish()
            }
            Step.IDLE -> {}
        }
    }

    private fun track() {
        val mine = SlayerBoss.sightings().filter { it.mine() }
        val now = System.currentTimeMillis()
        if (mine.isNotEmpty()) sawFight = now
        else if (sawFight > 0 && now - sawFight > FIGHT_OVER_MS) {
            sawFight = 0
            spent = false
        }
        // the demons' own phases are part of the same fight
        opener = mine.any { it.part() == SlayerBoss.Part.BOSS || it.part() == SlayerBoss.Part.QUAZII || it.part() == SlayerBoss.Part.TYPHOEUS }
    }

    private fun begin(self: LocalPlayer): Boolean {
        if (!opener || spent) return false
        val slot = find(self) ?: run { spent = true; return false }
        orbSlot = slot
        returnTo = if (owedReturn >= 0) owedReturn else self.inventory.selectedSlot
        owedReturn = -1
        armedTick = clicker.tick
        swappedTick = Long.MIN_VALUE
        pressedTick = Long.MIN_VALUE
        step = Step.SWAP
        return true
    }

    private fun find(self: LocalPlayer): Int? {
        val wanted = id().trim()
        if (wanted.isNotEmpty()) return Hotbar.slotOfId(self, wanted)
        return (0 until 9).firstOrNull { ItemTags.skyblockCategory(self.inventory.getItem(it)).startsWith("DEPLOYABLE") }
    }

    private fun payBack(self: LocalPlayer) {
        if (self.inventory.selectedSlot == orbSlot) self.inventory.selectedSlot = owedReturn
        owedReturn = -1
    }

    private fun finish() {
        step = Step.IDLE
        clicker.settle()
        spent = true
    }

    private fun abandon() {
        if (step == Step.IDLE) return
        if (step == Step.RESTORE) spent = true
        if (returnTo >= 0 && returnTo != orbSlot) owedReturn = returnTo
        step = Step.IDLE
        clicker.settle()
    }

    private companion object {
        const val FIGHT_OVER_MS = 8000L
        const val DEADLINE_TICKS = 60L
    }
}

/** The blaze daggers: each family has two attunements, and right click cycles between them. */
internal object BlazeDaggers {
    class Pick(val slot: Int, val cycle: Boolean, val known: Boolean)

    private val ASHEN_AURIC = setOf("FIREDUST_DAGGER", "BURSTFIRE_DAGGER", "HEARTFIRE_DAGGER")
    private val SPIRIT_CRYSTAL = setOf("MAWDREDGE_DAGGER", "TWILIGHT_DAGGER", "DEATHRIPPER_DAGGER")

    fun familyOf(stack: ItemStack): Set<SlayerBoss.Attunement>? = when (ItemTags.skyblockId(stack)) {
        in ASHEN_AURIC -> setOf(SlayerBoss.Attunement.ASHEN, SlayerBoss.Attunement.AURIC)
        in SPIRIT_CRYSTAL -> setOf(SlayerBoss.Attunement.SPIRIT, SlayerBoss.Attunement.CRYSTAL)
        else -> null
    }

    /** Reads the attunement the dagger is set to from its name or lore. */
    fun attunementOf(stack: ItemStack): SlayerBoss.Attunement? {
        if (familyOf(stack) == null) return null
        val text = (listOf(stack.hoverName.string) + (stack.get(DataComponents.LORE)?.lines()?.map { it.string } ?: emptyList())).joinToString(" ").uppercase()
        return familyOf(stack)!!.firstOrNull { "ATTUNED: ${it.name}" in text || "${it.name} ATTUNEMENT" in text }
    }

    fun pick(inventory: Inventory, shield: SlayerBoss.Attunement): Pick? {
        val slots = (0 until 9).filter { familyOf(inventory.getItem(it))?.contains(shield) == true }
        if (slots.isEmpty()) return null
        slots.firstOrNull { attunementOf(inventory.getItem(it)) == shield }?.let { return Pick(it, false, true) }
        val slot = slots.firstOrNull { it == inventory.selectedSlot } ?: slots.first()
        return Pick(slot, true, attunementOf(inventory.getItem(slot)) != null)
    }
}

/** Swaps to the dagger the struck boss's shield needs and right clicks it round to the right attunement. */
internal class AutoDaggerSwap(private val cycle: () -> Boolean, private val aggressive: () -> Boolean) {
    private val clicker = AbilityPress()
    @Volatile private var lastAttackId = 0
    @Volatile private var lastAttackAt = 0L
    private var answering: SlayerBoss.Attunement? = null
    private var pendingSlot = -1
    private var pendingWas: SlayerBoss.Attunement? = null
    private var swappedTick = Long.MIN_VALUE
    private var clickedAt = 0L
    private var attempts = 0

    fun pressing() = clicker.pressing()
    fun sawPacket(packet: Any) = clicker.sawPacket(packet)

    fun sawAttack(entityId: Int) {
        lastAttackId = entityId
        lastAttackAt = System.currentTimeMillis()
    }

    fun reset() {
        clicker.reset()
        swappedTick = Long.MIN_VALUE
        answering = null
        settled()
        clickedAt = 0
        lastAttackId = 0
        lastAttackAt = 0
    }

    fun tick(deploying: Boolean) {
        clicker.beginTick()
        val self = mc.player
        val now = System.currentTimeMillis()
        if (deploying || !handFree(self) || now - lastAttackAt > ATTACK_WINDOW_MS) return idle()
        self!!
        val shield = wanted() ?: return idle()
        if (shield != answering) {
            answering = shield
            settled()
        }
        val inventory = self.inventory
        if (!aggressive() && BlazeDaggers.familyOf(inventory.selectedItem) == null) return
        val pick = BlazeDaggers.pick(inventory, shield) ?: return
        when {
            inventory.selectedSlot != pick.slot -> {
                inventory.selectedSlot = pick.slot
                swappedTick = clicker.tick
            }
            !pick.cycle -> settled()
            !pick.known || !cycle() -> {}
            clicker.tick > swappedTick -> {
                if (pendingSlot >= 0) {
                    if (BlazeDaggers.attunementOf(inventory.getItem(pendingSlot)) != pendingWas) settled()
                    else if (now - clickedAt < if (attempts < QUICK_TRIES) RETRY_MS else SLOW_RETRY_MS) return
                }
                if (clicker.click()) {
                    pendingSlot = pick.slot
                    pendingWas = BlazeDaggers.attunementOf(inventory.getItem(pick.slot))
                    clickedAt = now
                    attempts++
                }
            }
        }
    }

    private fun settled() {
        clicker.settle()
        pendingSlot = -1
        pendingWas = null
        attempts = 0
    }

    private fun idle() {
        swappedTick = Long.MIN_VALUE
    }

    private fun wanted(): SlayerBoss.Attunement? {
        val candidates = SlayerBoss.sightings().filter { it.mine() && !it.immune() }
        val on = candidates.firstOrNull { it.body().id == lastAttackId } ?: candidates.firstOrNull() ?: return null
        on.attunement()?.let { return it }
        val announced = SlayerBoss.attunement()
        return if (announced != null && on.part().shields(announced)) announced else null
    }

    private companion object {
        const val RETRY_MS = 500L
        const val SLOW_RETRY_MS = 3000L
        const val QUICK_TRIES = 3
        const val ATTACK_WINDOW_MS = 1000L
    }
}

/** Casts Soulcry while you are fighting, once its cooldown has run. */
internal class AutoSoulcry(private val cooldownSeconds: () -> Double) {
    private val clicker = AbilityPress()
    @Volatile private var lastAttackAt = 0L
    private var castAt = 0L
    private var seen = 0
    private var requested = false

    val casts get() = clicker.landed
    fun pressing() = clicker.pressing()
    fun sawPacket(packet: Any) = clicker.sawPacket(packet)
    fun sawAttack() { lastAttackAt = System.currentTimeMillis() }
    fun requestCast() { requested = true }

    fun reset() {
        clicker.reset()
        castAt = 0
        lastAttackAt = 0
        requested = false
        seen = clicker.landed
    }

    fun tick(deploying: Boolean) {
        clicker.beginTick()
        if (clicker.landed != seen) {
            seen = clicker.landed
            castAt = System.currentTimeMillis()
        }
        val self = mc.player
        if (deploying || !handFree(self)) return clicker.settle()
        if (!requested && System.currentTimeMillis() - lastAttackAt > ATTACK_WINDOW_MS) return clicker.settle()
        if (!ItemTags.hasAbility(self!!.inventory.selectedItem, "Soulcry") || fresh()) {
            requested = false
            return clicker.settle()
        }
        if (clicker.click()) requested = false
    }

    fun fresh() = castAt > 0 && System.currentTimeMillis() - castAt < (cooldownSeconds() * 1000).toLong() + MARGIN_MS

    private companion object {
        const val ATTACK_WINDOW_MS = 1000L
        const val MARGIN_MS = 250L
    }
}

/**
 * Voidgloom hit phase: shoots its feet with the bow while the shield counts hits, swaps to the melee weapon for damage,
 * and stands down while it lasers. Casts Soulcry once before the bow comes out.
 */
internal class AutoHitPhase(private val bowId: () -> String, private val meleeId: () -> String, private val cry: AutoSoulcry) {
    enum class Phase { IDLE, DAMAGE, HITS, LASER }

    var phase = Phase.IDLE
        private set
    var firing = false
        private set
    private var aiming = false
    private var tick = 0L
    private var swappedTick = Long.MIN_VALUE
    private val carry = FloatArray(2)
    private var carried = false
    private var carryStarted = 0L
    private var carryCasts = 0
    private var carryBlockedUntil = Long.MIN_VALUE

    fun reset() {
        release()
        phase = Phase.IDLE
        swappedTick = Long.MIN_VALUE
        carried = false
        carryBlockedUntil = Long.MIN_VALUE
    }

    fun tick(boss: SlayerBoss.Sighting?, deploying: Boolean) {
        tick++
        if (deploying) return release()
        val self = mc.player
        when {
            !handFree(self) || boss == null -> standDown(Phase.IDLE)
            lasering(boss.body()) -> standDown(Phase.LASER)
            !boss.shielded() -> {
                release()
                announce(Phase.DAMAGE)
                hold(self!!, meleeId())
            }
            else -> {
                announce(Phase.HITS)
                if (carried && !cry.fresh() && tick > carryBlockedUntil) {
                    carried = false
                    carryStarted = tick
                    carryCasts = cry.casts
                }
                if (carried || carry(self!!)) {
                    if (!hold(self!!, bowId())) release() else fire(self, boss)
                }
            }
        }
    }

    private fun carry(self: LocalPlayer): Boolean {
        release()
        if (tick - carryStarted > CARRY_GRACE) {
            carried = true
            carryBlockedUntil = tick + CARRY_BACKOFF
            return true
        }
        if (!cry.fresh() && cry.casts <= carryCasts) {
            hold(self, meleeId())
            cry.requestCast()
            return false
        }
        carried = true
        return true
    }

    private fun hold(self: LocalPlayer, id: String): Boolean {
        if (id.isBlank()) return false
        val slot = Hotbar.slotOfId(self, id) ?: return false
        if (self.inventory.selectedSlot != slot) {
            self.inventory.selectedSlot = slot
            swappedTick = tick
            return false
        }
        return tick > swappedTick
    }

    private fun fire(self: LocalPlayer, boss: SlayerBoss.Sighting) {
        val box = boss.box()
        val want = RotationUtils.look(self.eyePosition, Vec3(box.center.x, box.minY, box.center.z))
        val step = RotationUtils.snapStep(SilentAim.sentYaw(self), SilentAim.sentPitch(self), want[0], want[1], MAX_YAW, MAX_PITCH, carry)
        if (!SilentAim.set(step[0], step[1], this)) return release()
        aiming = true
        if (!firing) {
            mc.options.keyUse.isDown = true
            firing = true
        }
    }

    private fun standDown(to: Phase) {
        release()
        announce(to)
    }

    private fun announce(to: Phase) {
        if (phase == to) return
        if (to == Phase.HITS) {
            carried = false
            carryStarted = tick
            carryBlockedUntil = Long.MIN_VALUE
            carryCasts = cry.casts
        }
        phase = to
    }

    private fun release() {
        if (firing) {
            firing = false
            KeyState.restore(mc, mc.options.keyUse, false)
        }
        if (aiming) {
            aiming = false
            SilentAim.release(this)
        }
        carry.fill(0f)
    }

    companion object {
        private const val GUARDIAN_RADIUS = 16.0
        private const val MAX_YAW = 25f
        private const val MAX_PITCH = 15f
        // ticks to wait for Soulcry before shooting anyway, and how long until we ask again
        private const val CARRY_GRACE = 20L
        private const val CARRY_BACKOFF = 100L

        fun lasering(boss: Entity?): Boolean {
            val level = mc.level ?: return false
            val at = boss?.position() ?: return false
            return level.entitiesForRendering().any { it is Guardian && it.position().closerThan(at, GUARDIAN_RADIUS) }
        }
    }
}
