package com.ashyaddon.features.variants

import com.odtheking.odin.clickgui.settings.impl.BooleanSetting
import com.odtheking.odin.features.Category
import com.odtheking.odin.features.Module
import com.odtheking.odin.features.impl.dungeon.map.DungeonScan
import com.odtheking.odin.features.impl.dungeon.map.tile.DungeonRoom

/**
 * Cheater mode for Odin's Dungeon Map. Odin's chunk scan already identifies every room in render distance;
 * the map only hides the ones nobody has opened. Odin's Dungeon Map has to be on for anything to show.
 */
object AshyDungeonMap : Module(
    name = "(A) Dungeon Map",
    category = Category.DUNGEON,
    description = "Shows rooms nobody has opened yet on Odin's Dungeon Map."
) {
    private val roomColours by BooleanSetting("Room Colours", true, desc = "Colours unopened rooms by their type. Off, they show in the Pending Room colour.")
    private val roomNames by BooleanSetting("Room Names", false, desc = "Names unopened rooms too.")

    // only rooms the world scan has identified, so map-only guesses stay hidden
    @JvmStatic
    fun reveals(room: DungeonRoom) = enabled && room.data != null

    @JvmStatic
    fun coloursRoom(room: DungeonRoom) = reveals(room) && roomColours

    @JvmStatic
    fun namesRoom(room: DungeonRoom) = reveals(room) && roomNames

    override fun onEnable() {
        super.onEnable()
        DungeonScan.refresh()
    }

    override fun onDisable() {
        super.onDisable()
        DungeonScan.refresh()
    }
}
