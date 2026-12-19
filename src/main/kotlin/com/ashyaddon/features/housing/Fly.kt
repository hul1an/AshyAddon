package com.ashyaddon.features.housing

import com.ashyaddon.utils.HypixelGame
import com.ashyaddon.Categories
import com.ashyaddon.events.TickStartEvent
import com.odtheking.odin.clickgui.settings.impl.BooleanSetting
import com.odtheking.odin.clickgui.settings.impl.NumberSetting
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Module
import net.minecraft.world.entity.player.Abilities

object Fly : Module(
    name = "(A) Fly",
    category = Categories.HOUSING,
    description = "Fly like it's creative. Only runs in Housing."
) {
    private val speed by NumberSetting("Speed", 2.0, 1.0..10.0, 0.1, desc = "How fast you fly, as a multiple of normal creative flight.", unit = "x")
    private val force by BooleanSetting("Force", true, desc = "Lets you fly even where the server doesn't allow it. Off, it only changes your fly speed.")

    private const val VANILLA_FLY_SPEED = 0.05f
    private var hadMayFly = false
    private var wasFlying = false
    private var hadFlyingSpeed = VANILLA_FLY_SPEED
    private var captured = false

    init {
        HypixelGame.wanted += this
        on<TickStartEvent> {
            val abilities = mc.player?.abilities ?: return@on
            if (!HypixelGame.inHousing()) return@on restore()
            if (!captured) capture(abilities)
            if (force) abilities.mayfly = true
            if (abilities.mayfly) {
                abilities.flying = true
                abilities.flyingSpeed = VANILLA_FLY_SPEED * speed.toFloat()
            }
        }
    }

    override fun onEnable() {
        captured = false
        HypixelGame.ask()
        super.onEnable()
    }

    override fun onDisable() {
        restore()
        super.onDisable()
    }

    private fun restore() {
        val abilities = mc.player?.abilities
        if (abilities != null && captured) {
            captured = false
            abilities.mayfly = hadMayFly
            abilities.flying = wasFlying && hadMayFly
            abilities.flyingSpeed = hadFlyingSpeed
        }
    }

    private fun capture(abilities: Abilities) {
        hadMayFly = abilities.mayfly
        wasFlying = abilities.flying
        hadFlyingSpeed = abilities.flyingSpeed
        captured = true
    }
}
