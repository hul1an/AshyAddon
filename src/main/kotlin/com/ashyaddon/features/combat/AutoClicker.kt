package com.ashyaddon.features.combat

import com.ashyaddon.Categories
import com.ashyaddon.events.TickStartEvent
import com.ashyaddon.features.misc.AntiBot
import com.ashyaddon.utils.ItemTags
import com.odtheking.odin.clickgui.settings.RenderableSetting.Companion.withDependency
import com.odtheking.odin.clickgui.settings.impl.BooleanSetting
import com.odtheking.odin.clickgui.settings.impl.NumberSetting
import com.odtheking.odin.clickgui.settings.impl.SelectorSetting
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Module
import net.minecraft.client.player.LocalPlayer
import net.minecraft.world.InteractionHand
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.phys.EntityHitResult
import kotlin.math.max
import kotlin.math.roundToLong
import kotlin.random.Random
import net.minecraft.world.item.component.SwingAnimation

object AutoClicker : Module(
    name = "(A) Auto Clicker",
    category = Categories.COMBAT,
    description = "Clicks for you while you hold attack."
) {
    private enum class Mode { ATTACK_COOLDOWN, NO_COOLDOWN }

    private val mode by SelectorSetting("Mode", Mode.ATTACK_COOLDOWN, desc = "Attack Cooldown waits for a full damage bar before each hit. No Cooldown clicks at the rate set below.")
    private val minDelay by NumberSetting("Min Delay", 40.0, 0.0..400.0, 5.0, desc = "The shortest gap between clicks.", unit = "ms").withDependency { mode == Mode.ATTACK_COOLDOWN }
    private val maxDelay by NumberSetting("Max Delay", 100.0, 0.0..400.0, 5.0, desc = "The longest gap between clicks. Each gap is picked between the two.", unit = "ms").withDependency { mode == Mode.ATTACK_COOLDOWN }
    private val targetOnly by BooleanSetting("Target Only", true, desc = "Only clicks when something is under your crosshair.").withDependency { mode == Mode.ATTACK_COOLDOWN }
    private val holdLeft by BooleanSetting("Hold Left Click", true, desc = "Only clicks while you hold the attack key. Off, it clicks on its own.").withDependency { mode == Mode.ATTACK_COOLDOWN }
    private val perTick by NumberSetting("Clicks per tick", 1, 1..20, 1, desc = "How many attacks go out each time it clicks.").withDependency { mode == Mode.ATTACK_COOLDOWN }
    private val cps by NumberSetting("CPS", 10.0, 0.0..20.0, 1.0, desc = "Clicks a second while you hold the attack key.").withDependency { mode == Mode.NO_COOLDOWN }
    private val humanization by BooleanSetting("Humanization", true, desc = "Varies the gap between clicks instead of clicking on a perfect rhythm.").withDependency { mode == Mode.NO_COOLDOWN }

    private var scheduledHit = 0L
    private var lastMode = mode

    init {
        on<TickStartEvent> {
            val player = mc.player
            if (lastMode != mode) scheduledHit = 0L.also { lastMode = mode }
            if (player == null || mc.gameMode == null || mc.gui.screen() != null) return@on run { scheduledHit = 0L }
            if (mode == Mode.NO_COOLDOWN) noCooldownTick(player) else attackCooldownTick(player)
        }
    }

    override fun onDisable() {
        scheduledHit = 0L
        super.onDisable()
    }

    private fun attackCooldownTick(player: LocalPlayer) {
        if ((holdLeft && !mc.options.keyAttack.isDown) || player.getAttackStrengthScale(0f) < 1f) return run { scheduledHit = 0L }
        val now = System.currentTimeMillis()
        if (scheduledHit == 0L) {
            val low = minDelay.toLong()
            val high = max(low, maxDelay.toLong())
            scheduledHit = now + Random.nextLong(low, high + 1)
            return
        }
        if (now < scheduledHit) return
        val hit = mc.hitResult as? EntityHitResult
        if (hit != null && hit.entity !== player) {
            val fair = fairGame(player, hit.entity)
            repeat(perTick) {
                if (fair) mc.gameMode?.attack(player, hit.entity)
                player.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT, false)
            }
            scheduledHit = 0L
        } else if (!targetOnly) {
            repeat(perTick) { player.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT, false) }
            scheduledHit = 0L
        }
    }

    private fun noCooldownTick(player: LocalPlayer) {
        if (!mc.options.keyAttack.isDown || cps < 1.0) return run { scheduledHit = 0L }
        val now = System.currentTimeMillis()
        if (scheduledHit == 0L) scheduledHit = now
        if (now < scheduledHit) return
        val hit = mc.hitResult as? EntityHitResult
        if (hit != null && hit.entity !== player && fairGame(player, hit.entity)) mc.gameMode?.attack(player, hit.entity)
        player.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT, false)
        scheduledHit = max(now, scheduledHit + interval())
    }

    // only weapons hit, and never a teammate or a bot
    private fun fairGame(player: LocalPlayer, other: Entity): Boolean =
        ItemTags.melee(player.getItemInHand(InteractionHand.MAIN_HAND)) && (other !is Player || AntiBot.isEnemy(other))

    private fun interval(): Long {
        val nominal = (1000.0 / cps).roundToLong()
        if (!humanization) return nominal
        val jitter = (Random.nextDouble() + Random.nextDouble() - 1.0) * nominal * 0.25
        return max(1L, (nominal + jitter).roundToLong())
    }
}
