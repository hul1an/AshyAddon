package com.ashyaddon.features.dungeon

import com.ashyaddon.utils.ScoreboardUtils
import com.odtheking.odin.clickgui.settings.impl.BooleanSetting
import com.odtheking.odin.clickgui.settings.impl.ColorSetting
import com.odtheking.odin.clickgui.settings.impl.SelectorSetting
import com.odtheking.odin.events.RenderExtractEvent
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Category
import com.odtheking.odin.features.Module
import com.odtheking.odin.features.impl.dungeon.map.DungeonScan
import com.odtheking.odin.features.impl.dungeon.map.tile.DoorType
import com.odtheking.odin.features.impl.dungeon.map.tile.DungeonDoor
import com.odtheking.odin.utils.Color
import com.odtheking.odin.utils.render.BoxStyle
import com.odtheking.odin.utils.render.drawStyledBox
import com.odtheking.odin.utils.skyblock.dungeon.DungeonUtils
import net.minecraft.core.BlockPos
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.phys.AABB

object DungeonDoors : Module(
    name = "(A) Dungeon Doors",
    category = Category.DUNGEON,
    description = "Boxes the shut wither and blood doors, green once you hold their key."
) {
    private enum class Mode(private val label: String) {
        SINGLE("Single"), ALL("All");
        override fun toString() = label
    }

    private val mode by SelectorSetting("Door Esp", Mode.SINGLE, desc = "Single boxes only the doors of the room you're in. All boxes every door on the floor.")
    private val throughWalls by BooleanSetting("Through Walls", true, desc = "Shows the boxes through walls.")
    private val style by SelectorSetting("Style", BoxStyle.FILLED_OUTLINE, desc = "How the boxes are drawn.")
    private val keyColor by ColorSetting("Key Color", Color(0x8000FF00.toInt()), true, desc = "A door you hold the key for.")
    private val lockedColor by ColorSetting("Locked Color", Color(0x80FF0000.toInt()), true, desc = "A door you don't hold the key for.")

    private const val DOOR_Y = 69

    init {
        on<RenderExtractEvent> {
            if (!DungeonUtils.inClear) return@on
            val level = mc.level ?: return@on
            val here = DungeonUtils.currentRoom?.tiles?.map { it.x + it.z * 6 }?.toSet()
            for (door in DungeonScan.doors.values) {
                if (mode == Mode.SINGLE && (here == null || !adjoins(door, here))) continue
                val at = BlockPos(door.worldX, DOOR_Y, door.worldZ)
                if (!level.hasChunk(at.x shr 4, at.z shr 4)) continue
                val block = level.getBlockState(at).block
                if (block == Blocks.AIR) continue
                val blood = block == Blocks.DYED_TERRACOTTA.red() || (block != Blocks.COAL_BLOCK && door.type == DoorType.Blood)
                val box = AABB(door.worldX - 1.0, DOOR_Y.toDouble(), door.worldZ - 1.0, door.worldX + 2.0, DOOR_Y + 4.0, door.worldZ + 2.0)
                val hasKey = if (blood) ScoreboardUtils.hasBloodKey() else ScoreboardUtils.hasWitherKey()
                drawStyledBox(box, if (hasKey) keyColor else lockedColor, style, !throughWalls)
            }
        }
    }

    private fun adjoins(door: DungeonDoor, room: Set<Int>) = door.originTileIndex in room || door.destinationTileIndex in room
}
