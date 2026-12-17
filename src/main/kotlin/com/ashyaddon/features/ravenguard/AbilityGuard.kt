package com.ashyaddon.features.ravenguard

import com.ashyaddon.Categories
import com.ashyaddon.events.TickStartEvent
import com.odtheking.odin.clickgui.settings.impl.BooleanSetting
import com.odtheking.odin.clickgui.settings.impl.NumberSetting
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Module
import net.minecraft.client.KeyMapping
import net.minecraft.client.player.LocalPlayer
import net.minecraft.world.InteractionHand

object AbilityGuard : Module(
    name = "(A) Ability Guard",
    category = Categories.RAVENGUARD,
    description = "Stops your item dropping when you spam an ability on cooldown."
) {
    private val guardDrop by BooleanSetting("Guard Drop Key", true, desc = "Stops the drop key throwing your item when an ability is on cooldown.")
    private val guardOffhand by BooleanSetting("Guard Offhand Key", true, desc = "The same for the offhand swap key.")
    private val ctrlOverride by BooleanSetting("Ctrl Forces Drop", true, desc = "Hold Ctrl to drop anyway.")
    private val lockout by NumberSetting("Manual Lockout", 0.0, 0.0..15.0, 0.5, desc = "How long the guard stays off after you drop something on purpose.", unit = "s")

    private var dropWasDown = false
    private var offhandWasDown = false
    private var lockoutUntil = 0L

    init {
        on<TickStartEvent> {
            val player = mc.player
            if (player == null || mc.gui.screen() != null) {
                dropWasDown = false
                offhandWasDown = false
                return@on
            }
            val blocked = shouldBlock(player)
            if (guardDrop) dropWasDown = handle(mc.options.keyDrop, dropWasDown, blocked)
            if (guardOffhand) offhandWasDown = handle(mc.options.keySwapOffhand, offhandWasDown, blocked)
        }
    }

    override fun onDisable() {
        dropWasDown = false
        offhandWasDown = false
        lockoutUntil = 0L
        super.onDisable()
    }

    private fun handle(key: KeyMapping, wasDown: Boolean, blocked: Boolean): Boolean {
        val down = key.isDown
        if (down && !wasDown && !blocked && lockout > 0.0) lockoutUntil = System.currentTimeMillis() + (lockout * 1000.0).toLong()
        if (blocked) while (key.consumeClick()) Unit
        return down
    }

    private fun shouldBlock(player: LocalPlayer): Boolean {
        if (ctrlOverride && mc.hasControlDown()) return false
        if (lockout > 0.0 && System.currentTimeMillis() < lockoutUntil) return false
        val held = player.getItemInHand(InteractionHand.MAIN_HAND)
        return !held.isEmpty && player.cooldowns.isOnCooldown(held)
    }
}
