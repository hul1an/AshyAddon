package com.ashyaddon.features.dungeon

import com.odtheking.odin.clickgui.settings.impl.BooleanSetting
import com.odtheking.odin.clickgui.settings.impl.StringSetting
import com.odtheking.odin.events.ScreenEvent
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Category
import com.odtheking.odin.features.Module
import com.odtheking.odin.utils.skyblock.dungeon.DungeonUtils
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.network.protocol.game.ServerboundContainerClosePacket

object AutoClose : Module(
    name = "(A) Auto Close",
    category = Category.DUNGEON,
    description = "Closes dungeon chests before their menu opens."
) {
    private val titles by StringSetting("Titles", "Chest, Large Chest", 128, desc = "The menu titles to close on sight, comma separated.", placeholder = "")
    private val dungeonsOnly by BooleanSetting("Dungeons Only", true, desc = "Only closes these menus inside a dungeon.")

    init {
        on<ScreenEvent.Open> {
            val self = mc.player ?: return@on
            val container = screen as? AbstractContainerScreen<*> ?: return@on
            if (dungeonsOnly && !DungeonUtils.inDungeons) return@on
            val title = container.title.string.trim().lowercase()
            if (titles.split(",").none { it.trim().lowercase() == title }) return@on
            cancel()
            self.connection.send(ServerboundContainerClosePacket(container.menu.containerId))
            self.containerMenu = self.inventoryMenu
        }
    }
}
