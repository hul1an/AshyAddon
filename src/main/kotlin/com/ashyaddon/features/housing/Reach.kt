package com.ashyaddon.features.housing

import com.ashyaddon.utils.HypixelGame
import com.ashyaddon.Categories
import com.ashyaddon.events.TickStartEvent
import com.odtheking.odin.clickgui.settings.impl.NumberSetting
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Module
import net.minecraft.core.Holder
import net.minecraft.resources.Identifier
import net.minecraft.world.entity.ai.attributes.Attribute
import net.minecraft.world.entity.ai.attributes.AttributeModifier
import net.minecraft.world.entity.ai.attributes.Attributes

object Reach : Module(
    name = "(A) Reach",
    category = Categories.HOUSING,
    description = "Hit and place from further away. Only runs in Housing."
) {
    private val entityReach by NumberSetting("Entity Reach", 4.5, 3.0..12.0, 0.1, desc = "Your total hit range in blocks. Normal is 3.", unit = "b")
    private val blockReach by NumberSetting("Block Reach", 6.0, 4.5..16.0, 0.1, desc = "How far you can place and break, in blocks. Normal is 4.5.", unit = "b")

    private val ENTITY_ID = Identifier.fromNamespaceAndPath("ashyaddon", "reach_entity")
    private val BLOCK_ID = Identifier.fromNamespaceAndPath("ashyaddon", "reach_block")
    private const val VANILLA_ENTITY = 3.0
    private const val VANILLA_BLOCK = 4.5

    init {
        HypixelGame.wanted += this
        on<TickStartEvent> {
            if (!HypixelGame.inHousing()) return@on remove()
            apply(Attributes.ENTITY_INTERACTION_RANGE, ENTITY_ID, entityReach - VANILLA_ENTITY)
            apply(Attributes.BLOCK_INTERACTION_RANGE, BLOCK_ID, blockReach - VANILLA_BLOCK)
        }
    }

    override fun onEnable() {
        HypixelGame.ask()
        super.onEnable()
    }

    override fun onDisable() {
        remove()
        super.onDisable()
    }

    private fun remove() {
        mc.player?.getAttribute(Attributes.ENTITY_INTERACTION_RANGE)?.removeModifier(ENTITY_ID)
        mc.player?.getAttribute(Attributes.BLOCK_INTERACTION_RANGE)?.removeModifier(BLOCK_ID)
    }

    private fun apply(attribute: Holder<Attribute>, id: Identifier, bonus: Double) {
        mc.player?.getAttribute(attribute)?.addOrUpdateTransientModifier(AttributeModifier(id, bonus, AttributeModifier.Operation.ADD_VALUE))
    }
}
