package com.ashyaddon.features.housing

import com.ashyaddon.utils.HypixelGame
import com.ashyaddon.Categories
import com.ashyaddon.events.TickStartEvent
import com.odtheking.odin.clickgui.settings.impl.BooleanSetting
import com.odtheking.odin.clickgui.settings.impl.NumberSetting
import com.odtheking.odin.clickgui.settings.impl.SelectorSetting
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Module
import net.minecraft.client.player.LocalPlayer
import net.minecraft.resources.Identifier
import net.minecraft.world.entity.ai.attributes.AttributeModifier
import net.minecraft.world.entity.ai.attributes.Attributes
import kotlin.math.max
import kotlin.math.min

object Speed : Module(
    name = "(A) Speed",
    category = Categories.HOUSING,
    description = "Move faster. Only runs in Housing."
) {
    private enum class Mode(private val label: String) {
        ATTRIBUTE("Attribute"), MOTION("Motion");
        override fun toString() = label
    }

    private val mode by SelectorSetting("Mode", Mode.ATTRIBUTE, desc = "Two ways of going faster. Try the other one if this one doesn't work.")
    private val multiplier by NumberSetting("Multiplier", 1.5, 1.0..5.0, 0.1, desc = "How much faster you walk.", unit = "x")
    private val groundedOnly by BooleanSetting("Grounded Only", true, desc = "Leaves your movement in the air alone.")

    private val SPEED_ID = Identifier.fromNamespaceAndPath("ashyaddon", "speed")
    // ground friction 0.546 over the 1.2 sprint-jump boost; the most a ground tick can keep
    private const val GROUND_KEEP = 0.454

    init {
        HypixelGame.wanted += this
        on<TickStartEvent> {
            val player = mc.player ?: return@on
            if (!HypixelGame.inHousing()) return@on remove(player)
            val allowed = !groundedOnly || player.onGround()
            if (mode == Mode.ATTRIBUTE) {
                if (!allowed) return@on remove(player)
                player.getAttribute(Attributes.MOVEMENT_SPEED)
                    ?.addOrUpdateTransientModifier(AttributeModifier(SPEED_ID, multiplier - 1.0, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL))
                return@on
            }
            remove(player)
            if (!allowed) return@on
            val movement = player.deltaMovement
            val horizontal = movement.horizontalDistance()
            if (horizontal < 0.001) return@on
            val cap = player.speed * (multiplier / GROUND_KEEP - 1.0)
            val scale = min(horizontal * multiplier, max(cap, horizontal)) / horizontal
            player.setDeltaMovement(movement.x * scale, movement.y, movement.z * scale)
        }
    }

    override fun onEnable() {
        HypixelGame.ask()
        super.onEnable()
    }

    override fun onDisable() {
        mc.player?.let { remove(it) }
        super.onDisable()
    }

    private fun remove(player: LocalPlayer) {
        player.getAttribute(Attributes.MOVEMENT_SPEED)?.removeModifier(SPEED_ID)
    }
}
