package com.ashyaddon.features.housing

import com.ashyaddon.Categories
import com.odtheking.odin.clickgui.settings.impl.BooleanSetting
import com.odtheking.odin.clickgui.settings.impl.NumberSetting
import com.odtheking.odin.events.core.onReceive
import com.odtheking.odin.features.Module
import net.minecraft.network.protocol.game.ClientboundExplodePacket
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket

object AntiKnockback : Module(
    name = "(A) Anti Knockback",
    category = Categories.HOUSING,
    description = "Take less knockback."
) {
    private val strength by NumberSetting("Strength", 100.0, 0.0..100.0, 1.0, desc = "How much knockback to remove. 100 removes all of it.", unit = "%")
    private val explosions by BooleanSetting("Explosions", true, desc = "Also reduces knockback from explosions.")

    init {
        onReceive<ClientboundSetEntityMotionPacket> { event ->
            if (id() != mc.player?.id) return@onReceive
            event.cancel()
            val keep = 1.0 - strength / 100.0
            if (keep <= 0.0) return@onReceive
            val scaled = movement().scale(keep)
            mc.execute { mc.player?.deltaMovement = scaled }
        }

        onReceive<ClientboundExplodePacket> {
            if (!explosions) return@onReceive
            val keep = 1.0 - strength / 100.0
            mc.execute { mc.player?.let { it.deltaMovement = it.deltaMovement.scale(keep) } }
        }
    }
}
