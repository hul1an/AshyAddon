package com.ashyaddon.features.rift

import com.ashyaddon.Categories
import com.ashyaddon.events.TickStartEvent
import com.ashyaddon.utils.NickLookups
import com.odtheking.odin.clickgui.settings.impl.BooleanSetting
import com.odtheking.odin.events.RenderExtractEvent
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Module
import com.odtheking.odin.utils.Color
import com.odtheking.odin.utils.render.BoxStyle
import com.odtheking.odin.utils.render.drawStyledBox
import net.minecraft.core.component.DataComponents
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.decoration.ArmorStand
import net.minecraft.world.phys.AABB

/** A larva is up to three head-wearing armor stands in a row; the hook catches the lot. */
object LarvaAura : Module(
    name = "(A) Larva Aura",
    category = Categories.RIFT,
    description = "While you hold a Larva Hook, turns to the nearest larva and keeps using the hook on it."
) {
    private val chams by BooleanSetting("Chams", true, desc = "While you hold a Larva Hook, draws larvae through walls so they are easy to spot.")

    // skull texture of a larva segment
    private const val LARVA_SKIN = "4ceb0ed8fc2272b3d3d820676d52a38e7b2e8da8c687a233e0dabaa16c0e96df"
    private const val SEGMENT_GAP = 1.2
    private const val MAX_SEGMENTS = 3
    private const val ESP_RANGE = 48.0
    private val COLOUR = Color(0xFFD9D4C8.toInt())
    private val LOCKED_FILL = Color(0x30D9D4C8)

    private val aura = object : RiftAura("LARVA_HOOK") {
        override fun isTarget(entity: Entity) = isLarva(entity)

        override fun group(seed: Entity): List<Entity> {
            val nearby = mc.level?.getEntities(seed, seed.boundingBox.inflate(SEGMENT_GAP * MAX_SEGMENTS)) { isLarva(it) } ?: return listOf(seed)
            val group = arrayListOf(seed)
            while (group.size < MAX_SEGMENTS) {
                val next = nearby.filter { it !in group }
                    .map { candidate -> candidate to group.minOf { gapSq(it.boundingBox, candidate.boundingBox) } }
                    .filter { it.second <= SEGMENT_GAP * SEGMENT_GAP }
                    .minByOrNull { it.second }?.first ?: break
                group += next
            }
            return group
        }
    }

    init {
        on<TickStartEvent> { aura.tick() }
        on<RenderExtractEvent> {
            val self = mc.player ?: return@on
            if (!aura.held || mc.gui.hud.isHidden) return@on
            if (chams) for (larva in mc.level?.getEntities(self, self.boundingBox.inflate(ESP_RANGE)) { isLarva(it) } ?: return@on)
                drawStyledBox(larva.boundingBox, COLOUR, BoxStyle.OUTLINE, false)
            val locked = aura.locked()
            if (locked.isNotEmpty()) drawStyledBox(locked.map { it.boundingBox }.reduce(AABB::minmax), LOCKED_FILL, BoxStyle.FILLED, false)
        }
    }

    override fun onDisable() {
        aura.standDown()
        super.onDisable()
    }

    private fun isLarva(entity: Entity) = entity is ArmorStand &&
        entity.getItemBySlot(EquipmentSlot.HEAD).get(DataComponents.PROFILE)?.partialProfile()?.properties()?.get("textures")?.let { NickLookups.skinHash(it) } == LARVA_SKIN

    private fun gapSq(a: AABB, b: AABB): Double {
        val dx = maxOf(0.0, a.minX - b.maxX, b.minX - a.maxX)
        val dy = maxOf(0.0, a.minY - b.maxY, b.minY - a.maxY)
        val dz = maxOf(0.0, a.minZ - b.maxZ, b.minZ - a.maxZ)
        return dx * dx + dy * dy + dz * dz
    }
}
