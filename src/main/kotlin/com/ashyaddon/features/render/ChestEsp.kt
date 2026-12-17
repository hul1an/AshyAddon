package com.ashyaddon.features.render

import com.odtheking.odin.clickgui.settings.RenderableSetting.Companion.withDependency
import com.odtheking.odin.clickgui.settings.impl.ColorSetting
import com.odtheking.odin.clickgui.settings.impl.SelectorSetting
import com.odtheking.odin.events.RenderExtractEvent
import com.odtheking.odin.events.TickEvent
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Category
import com.odtheking.odin.features.Module
import com.odtheking.odin.utils.Color
import com.odtheking.odin.utils.render.BoxStyle
import com.odtheking.odin.utils.render.drawStyledBox
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.core.BlockPos
import net.minecraft.world.level.block.ChestBlock
import net.minecraft.world.level.block.entity.ChestBlockEntity
import net.minecraft.world.level.block.state.properties.ChestType
import net.minecraft.world.phys.AABB

object ChestEsp : Module(
    name = "(A) Chest ESP",
    category = Category.RENDER,
    description = "Shows chests through walls."
) {
    private enum class Box(private val label: String, val style: BoxStyle?) {
        OUTLINE("Outline", BoxStyle.OUTLINE), FILLED("Outline + Fill", BoxStyle.FILLED_OUTLINE), NONE("None", null);
        override fun toString() = label
    }

    private val box by SelectorSetting("Box", Box.OUTLINE, desc = "Draws a box around each chest, seen through walls.")
    private val colour by ColorSetting("Color", Color(0xFFFFAA00.toInt()), true, desc = "The colour of the box.").withDependency { box != Box.NONE }

    private const val SCAN_TICKS = 10
    // a chest model is 14x14x14 pixels in a 16 pixel block
    private const val INSET = 0.0625
    private const val HEIGHT = 0.875

    private var chests = listOf<AABB>()
    private var ticks = SCAN_TICKS

    init {
        on<TickEvent.End> {
            if (box == Box.NONE || ++ticks < SCAN_TICKS) return@on
            ticks = 0
            val player = mc.player ?: return@on run { chests = listOf() }
            val found = ArrayList<AABB>()
            val radius = mc.options.effectiveRenderDistance
            val centreX = player.blockPosition().x shr 4
            val centreZ = player.blockPosition().z shr 4
            for (x in centreX - radius..centreX + radius) for (z in centreZ - radius..centreZ + radius) {
                if (!level.hasChunk(x, z)) continue
                for (entity in level.getChunk(x, z).blockEntities.values) {
                    if (entity is ChestBlockEntity) shape(level, entity.blockPos)?.let { found.add(it) }
                }
            }
            chests = found
        }

        on<RenderExtractEvent> {
            val style = box.style ?: return@on
            for (shape in chests) drawStyledBox(shape, colour, style, false)
        }
    }

    private fun single(pos: BlockPos) = AABB(pos.x + INSET, pos.y.toDouble(), pos.z + INSET, pos.x + 1 - INSET, pos.y + HEIGHT, pos.z + 1 - INSET)

    /** One box per double chest, drawn by the half with the larger packed position. */
    private fun shape(level: ClientLevel, pos: BlockPos): AABB? {
        val state = level.getBlockState(pos)
        if (!state.hasProperty(ChestBlock.TYPE) || state.getValue(ChestBlock.TYPE) == ChestType.SINGLE) return single(pos)
        val partner = pos.relative(ChestBlock.getConnectedDirection(state))
        val other = level.getBlockState(partner)
        if (!other.`is`(state.block) || !other.hasProperty(ChestBlock.TYPE) || other.getValue(ChestBlock.TYPE) == ChestType.SINGLE) return single(pos)
        return if (partner.asLong() < pos.asLong()) null else single(pos).minmax(single(partner))
    }

    override fun onDisable() {
        super.onDisable()
        chests = listOf()
        ticks = SCAN_TICKS
    }
}
