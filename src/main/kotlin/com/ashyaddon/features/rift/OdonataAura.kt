package com.ashyaddon.features.rift

import com.ashyaddon.Categories
import com.ashyaddon.events.TickStartEvent
import com.ashyaddon.utils.NickLookups
import com.odtheking.odin.events.RenderExtractEvent
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Module
import com.odtheking.odin.utils.Color
import com.odtheking.odin.utils.render.BoxStyle
import com.odtheking.odin.utils.render.drawStyledBox
import com.odtheking.odin.utils.skyblock.Island
import com.odtheking.odin.utils.skyblock.LocationUtils
import net.minecraft.core.component.DataComponents
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.decoration.ArmorStand

/** An odonata is an armor stand holding its skull in the main hand. */
object OdonataAura : Module(
    name = "(A) Odonata Aura",
    category = Categories.RIFT,
    description = "While you hold an Empty Odonata Bottle, turns to the nearest odonata and keeps using the bottle on it until it is caught. Also boxes every odonata in blue."
) {
    // skull texture an odonata holds
    private const val ODONATA_SKIN = "9fd806defdfdf59b1f2609c8ee364666de66127a623415b5430c9358c601ef7c"
    private const val ESP_RANGE = 48.0
    private val COLOUR = Color(0xFF3FAAF5.toInt())

    private val aura = object : RiftAura("EMPTY_ODONATA_BOTTLE") {
        override fun isTarget(entity: Entity) = isOdonata(entity)
    }

    init {
        on<TickStartEvent> { aura.tick() }
        on<RenderExtractEvent> {
            val self = mc.player ?: return@on
            if (mc.gui.hud.isHidden || !LocationUtils.isCurrentArea(Island.Rift)) return@on
            for (odonata in mc.level?.getEntities(self, self.boundingBox.inflate(ESP_RANGE)) { isOdonata(it) } ?: return@on)
                drawStyledBox(odonata.boundingBox, COLOUR, BoxStyle.OUTLINE, false)
        }
    }

    override fun onDisable() {
        aura.standDown()
        super.onDisable()
    }

    private fun isOdonata(entity: Entity) = entity is ArmorStand &&
        entity.getItemBySlot(EquipmentSlot.MAINHAND).get(DataComponents.PROFILE)?.partialProfile()?.properties()?.get("textures")?.let { NickLookups.skinHash(it) } == ODONATA_SKIN
}
