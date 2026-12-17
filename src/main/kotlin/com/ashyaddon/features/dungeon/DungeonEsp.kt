package com.ashyaddon.features.dungeon

import com.ashyaddon.events.TickStartEvent
import com.ashyaddon.events.WorldChangeEvent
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
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.ambient.Bat
import net.minecraft.world.entity.boss.wither.WitherBoss
import net.minecraft.world.entity.decoration.ArmorStand
import net.minecraft.world.entity.player.Player
import net.minecraft.world.phys.AABB

object DungeonEsp : Module(
    name = "(A) Dungeon ESP",
    category = Category.DUNGEON,
    description = "Boxes starred mobs, keys, bats and the active wither boss in dungeons."
) {
    private val throughWalls by BooleanSetting("Through Walls", true, desc = "Shows these boxes through walls.")
    private val style by SelectorSetting("Style", BoxStyle.OUTLINE, desc = "How the boxes are drawn.")
    private val starred by BooleanSetting("Render Starred Mobs", true, desc = "Boxes the starred mobs you need to kill.")
    private val mobColor by ColorSetting("Mobs Color", Color(0x80B2FFFF.toInt()), true, desc = "The box colour for starred mobs.").withDependency { starred }
    private val felColor by ColorSetting("Fels Color", Color(0x80880808.toInt()), true, desc = "The box colour for fels.").withDependency { starred }
    private val hideOtherTags by BooleanSetting("Hide Other Nametags", false, desc = "Hides the names of mobs that aren't starred. Players and terminals keep theirs.").withDependency { starred }
    private val keys by BooleanSetting("Key ESP", true, desc = "Boxes the wither and blood keys.")
    private val witherKeyColor by ColorSetting("Wither Key Color", Color(0xFF000000.toInt()), true, desc = "The box colour for a wither key.").withDependency { keys }
    private val bloodKeyColor by ColorSetting("Blood Key Color", Color(0xFFFF0000.toInt()), true, desc = "The box colour for the blood key.").withDependency { keys }
    private val bats by BooleanSetting("Bat ESP", false, desc = "Boxes bats, which can be secrets.")
    private val batColor by ColorSetting("Bat Color", Color(0xFFAA00FF.toInt()), true, desc = "The bats' box colour.").withDependency { bats }
    private val withers by BooleanSetting("Render Wither Bosses", true, desc = "Boxes the wither boss you're fighting in F7 and M7.")
    private val witherColor by ColorSetting("Wither Boss Color", Color(0x80B4B4C8.toInt()), true, desc = "The box colour for the wither bosses.").withDependency { withers }

    // a wither still spawning in has exactly this many invulnerable ticks
    private const val SPAWNING = 800
    private const val STAR = '✯'
    private const val HEART = '❤'
    // starred tags float 1.5 to 3 blocks over the mob they name
    private const val TAG_DROP = 3.0

    // mob id to the name on its starred tag
    private val starredMobs = HashMap<Int, String>()
    private var keyId = -1
    private var bloodKey = false

    init {
        on<WorldChangeEvent> {
            starredMobs.clear()
            keyId = -1
        }
        on<TickStartEvent> {
            val level = mc.level ?: return@on
            if (!DungeonUtils.inDungeons) return@on
            starredMobs.keys.removeIf { level.getEntity(it)?.isAlive != true }
            if (keyId != -1 && level.getEntity(keyId)?.isAlive != true) keyId = -1
            for (entity in level.entitiesForRendering()) {
                if (entity !is ArmorStand) continue
                val name = entity.customName?.string ?: continue
                if (keys && !DungeonUtils.inBoss && keyId == -1) when (name) {
                    "Wither Key" -> { keyId = entity.id; bloodKey = false }
                    "Blood Key" -> { keyId = entity.id; bloodKey = true }
                }
                if (!starred || !name.contains(HEART)) continue
                if (STAR in name) mobUnder(entity)?.let { starredMobs[it.id] = name }
                else if (hideOtherTags && !DungeonUtils.inBoss) entity.isCustomNameVisible = false
            }
        }
        on<RenderExtractEvent> {
            if (!DungeonUtils.inDungeons) return@on
            val level = mc.level ?: return@on
            if (starred) for ((id, name) in starredMobs) {
                val mob = level.getEntity(id) ?: continue
                drawStyledBox(mob.boundingBox, if (name.contains("Fel", true)) felColor else mobColor, style, !throughWalls)
            }
            if (keys && keyId != -1) level.getEntity(keyId)?.let {
                drawStyledBox(AABB.unitCubeFromLowerCorner(it.position().add(-0.5, 1.0, -0.5)), if (bloodKey) bloodKeyColor else witherKeyColor, style, !throughWalls)
            }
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

    override fun onDisable() {
        starredMobs.clear()
        keyId = -1
        super.onDisable()
    }

    private fun mobUnder(tag: ArmorStand): Entity? {
        val below = tag.boundingBox.expandTowards(0.0, -TAG_DROP, 0.0)
        return mc.level?.getEntities(tag, below) { it !is ArmorStand && it !== mc.player && it.isAlive && (it !is Player || it.uuid.version() == 2) }
            ?.minByOrNull { tag.distanceToSqr(it) }
    }
}
