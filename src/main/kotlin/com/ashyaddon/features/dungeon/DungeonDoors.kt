package com.ashyaddon.features.dungeon

import com.ashyaddon.Categories
import com.ashyaddon.events.WorldChangeEvent
import com.ashyaddon.utils.ScoreboardUtils
import com.ashyaddon.utils.SeeThroughBlocks
import com.odtheking.odin.clickgui.settings.impl.BooleanSetting
import com.odtheking.odin.clickgui.settings.impl.ColorSetting
import com.odtheking.odin.clickgui.settings.impl.NumberSetting
import com.odtheking.odin.clickgui.settings.impl.SelectorSetting
import com.odtheking.odin.events.RenderExtractEvent
import com.odtheking.odin.events.TickEvent
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Module
import com.odtheking.odin.features.impl.dungeon.map.DungeonScan
import com.odtheking.odin.features.impl.dungeon.map.tile.DoorType
import com.odtheking.odin.features.impl.dungeon.map.tile.DungeonDoor
import com.odtheking.odin.utils.Color
import com.odtheking.odin.utils.Color.Companion.multiplyAlpha
import com.odtheking.odin.utils.Color.Companion.withAlpha
import com.odtheking.odin.utils.render.BoxStyle
import com.odtheking.odin.utils.render.drawFilledBox
import com.odtheking.odin.utils.render.drawStyledBox
import com.odtheking.odin.utils.render.drawWireFrameBox
import com.odtheking.odin.utils.skyblock.dungeon.DungeonUtils
import it.unimi.dsi.fastutil.longs.LongOpenHashSet
import net.minecraft.core.BlockPos
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.phys.AABB

object DungeonDoors : Module(
    name = "(A) Dungeon Doors",
    category = Categories.ASHY_DUNGEON,
    description = "Boxes the shut wither and blood doors, green once you hold their key."
) {
    private enum class Mode(private val label: String) {
        SINGLE("Single"), ALL("All");
        override fun toString() = label
    }

    private val mode by SelectorSetting("Door Esp", Mode.SINGLE, desc = "Single boxes only the doors of the room you're in. All boxes every door on the floor.")
    private val throughWalls by BooleanSetting("Through Walls", true, desc = "Shows the boxes through walls.")
    private val style by SelectorSetting("Style", BoxStyle.FILLED_OUTLINE, desc = "How the boxes are drawn.")
    private val opacity by NumberSetting("Door Opacity", 100, 0..100, 5, desc = "How solid the wither and blood doors look. Lower it to see through the door into the room behind; at 0 the door is not drawn at all.", unit = "%")
    private val keyColor by ColorSetting("Key Color", Color(0x8000FF00.toInt()), true, desc = "A door you hold the key for.")
    private val lockedColor by ColorSetting("Locked Color", Color(0x80FF0000.toInt()), true, desc = "A door you don't hold the key for.")

    private const val DOOR_Y = 69
    private val COAL = Color(0xFF181818.toInt())
    private val BLOOD = Color(0xFF8E3C2E.toInt())

    private class ShutDoor(val box: AABB, val blood: Boolean, val blocks: List<BlockPos>)

    private var shut = emptyList<ShutDoor>()

    init {
        on<TickEvent.End> {
            shut = collect()
            SeeThroughBlocks.set(LongOpenHashSet(shut.flatMap { door -> door.blocks.map { it.asLong() } }))
        }

        on<WorldChangeEvent> { forget() }

        on<RenderExtractEvent> {
            val solid = opacity / 100f
            for (door in shut) {
                // a hair in, so its faces don't flicker against the frame
                if (opacity in 1..99 && door.blocks.isNotEmpty()) drawFilledBox(door.box.deflate(0.005), (if (door.blood) BLOOD else COAL).withAlpha(solid), true)
                val hasKey = if (door.blood) ScoreboardUtils.hasBloodKey() else ScoreboardUtils.hasWitherKey()
                val color = if (hasKey) keyColor else lockedColor
                if (opacity == 100) drawStyledBox(door.box, color, style, !throughWalls)
                else {
                    if (style != BoxStyle.OUTLINE) drawFilledBox(door.box, color.multiplyAlpha(solid), !throughWalls)
                    if (style != BoxStyle.FILLED) drawWireFrameBox(door.box, color, depth = !throughWalls)
                }
            }
        }
    }

    override fun onDisable() {
        forget()
        super.onDisable()
    }

    private fun forget() {
        shut = emptyList()
        SeeThroughBlocks.clear()
    }

    private fun collect(): List<ShutDoor> {
        val level = mc.level ?: return emptyList()
        if (!DungeonUtils.inClear) return emptyList()
        val here = DungeonUtils.currentRoom?.tiles?.map { it.x + it.z * 6 }?.toSet()
        return DungeonScan.doors.values.mapNotNull { door ->
            if (mode == Mode.SINGLE && (here == null || !adjoins(door, here))) return@mapNotNull null
            val at = BlockPos(door.worldX, DOOR_Y, door.worldZ)
            if (!level.hasChunk(at.x shr 4, at.z shr 4)) return@mapNotNull null
            val block = level.getBlockState(at).block
            if (block == Blocks.AIR) return@mapNotNull null
            val blood = block == Blocks.DYED_TERRACOTTA.red() || (block != Blocks.COAL_BLOCK && door.type == DoorType.Blood)
            val blocks = if (opacity == 100) emptyList() else BlockPos.betweenClosed(at.offset(-1, 0, -1), at.offset(1, 3, 1))
                .filter { level.getBlockState(it).block.let { part -> part == Blocks.COAL_BLOCK || part == Blocks.DYED_TERRACOTTA.red() } }.map { it.immutable() }
            ShutDoor(AABB(at.x - 1.0, at.y.toDouble(), at.z - 1.0, at.x + 2.0, at.y + 4.0, at.z + 2.0), blood, blocks)
        }
    }

    private fun adjoins(door: DungeonDoor, room: Set<Int>) = door.originTileIndex in room || door.destinationTileIndex in room
}
