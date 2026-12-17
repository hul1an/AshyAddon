package com.ashyaddon.features.dungeon

import com.odtheking.odin.clickgui.settings.RenderableSetting.Companion.withDependency
import com.odtheking.odin.clickgui.settings.impl.BooleanSetting
import com.odtheking.odin.clickgui.settings.impl.ColorSetting
import com.odtheking.odin.clickgui.settings.impl.SelectorSetting
import com.odtheking.odin.events.RenderExtractEvent
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Category
import com.odtheking.odin.features.Module
import com.odtheking.odin.utils.Color
import com.odtheking.odin.utils.render.BoxStyle
import com.odtheking.odin.utils.render.drawStyledBox
import com.odtheking.odin.utils.skyblock.dungeon.DungeonUtils
import net.minecraft.world.entity.ambient.Bat
import net.minecraft.world.entity.boss.wither.WitherBoss

object DungeonEsp : Module(
    name = "(A) Dungeon ESP",
    category = Category.DUNGEON,
    description = "Boxes bats and the active wither boss in dungeons."
) {
    private val throughWalls by BooleanSetting("Through Walls", true, desc = "Shows these boxes through walls.")
    private val style by SelectorSetting("Style", BoxStyle.OUTLINE, desc = "How the boxes are drawn.")
    private val bats by BooleanSetting("Bat ESP", false, desc = "Boxes bats, which can be secrets.")
    private val batColor by ColorSetting("Bat Color", Color(0xFFAA00FF.toInt()), true, desc = "The bats' box colour.").withDependency { bats }
    private val withers by BooleanSetting("Render Wither Bosses", true, desc = "Boxes the wither boss you're fighting in F7 and M7.")
    private val witherColor by ColorSetting("Wither Boss Color", Color(0x80B4B4C8.toInt()), true, desc = "The box colour for the wither bosses.").withDependency { withers }

    // a wither still spawning in has exactly this many invulnerable ticks
    private const val SPAWNING = 800

    init {
        on<RenderExtractEvent> {
            if (!DungeonUtils.inDungeons) return@on
            val level = mc.level ?: return@on
            for (entity in level.entitiesForRendering()) {
                when {
                    bats && entity is Bat && entity.isAlive ->
                        drawStyledBox(entity.boundingBox, batColor, style, !throughWalls)
                    withers && DungeonUtils.inBoss && entity is WitherBoss && !entity.isInvisible && entity.invulnerableTicks != SPAWNING ->
                        drawStyledBox(entity.boundingBox.inflate(1.0, 0.0, 1.0), witherColor, style, !throughWalls)
                }
            }
        }
    }
}
