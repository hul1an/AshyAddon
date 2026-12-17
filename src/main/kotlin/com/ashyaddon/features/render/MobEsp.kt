package com.ashyaddon.features.render

import com.ashyaddon.utils.SlayerBoss
import com.ashyaddon.utils.ashyMessage
import com.odtheking.odin.clickgui.settings.RenderableSetting.Companion.withDependency
import com.odtheking.odin.clickgui.settings.impl.ActionSetting
import com.odtheking.odin.clickgui.settings.impl.BooleanSetting
import com.odtheking.odin.clickgui.settings.impl.ColorSetting
import com.odtheking.odin.clickgui.settings.impl.NumberSetting
import com.odtheking.odin.clickgui.settings.impl.StringSetting
import com.odtheking.odin.events.RenderExtractEvent
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Category
import com.odtheking.odin.features.Module
import com.odtheking.odin.utils.Color
import com.odtheking.odin.utils.noControlCodes
import com.odtheking.odin.utils.render.BoxStyle
import com.odtheking.odin.utils.render.drawStyledBox
import com.odtheking.odin.utils.render.drawText
import com.odtheking.odin.utils.render.drawTracer
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.decoration.ArmorStand
import net.minecraft.world.entity.player.Player
import net.minecraft.world.phys.EntityHitResult

/** Boxes mobs from a list of entity ids or name words, and slayer bosses found by [SlayerBoss]. */
object MobEsp : Module(
    name = "(A) Mob ESP",
    category = Category.RENDER,
    description = "Boxes mobs you pick and your slayer boss."
) {
    private var mobs by StringSetting("Mobs", "", 512, desc = "Entity ids or name words to box, comma separated, like blaze, zealot.", placeholder = "")
    private val addLooked by ActionSetting("Add Mob In Crosshair", desc = "Adds whatever mob you are looking at to the list.") { addLooked() }
    private val clearList by ActionSetting("Clear List", desc = "Empties the list.") { mobs = "" }
    private val matchNames by BooleanSetting("Match Names", true, desc = "Also matches mobs by their name and nametag, so renamed mobs still count.")
    private val listColor by ColorSetting("List Colour", Color(0xFF55FFFF.toInt()), true, desc = "The box colour for mobs on the list.")
    private val slayer by BooleanSetting("Slayer Boss", true, desc = "Boxes your slayer boss.")
    private val onlyMine by BooleanSetting("Only Mine", true, desc = "Only boxes your own boss.").withDependency { slayer }
    private val shieldColor by BooleanSetting("Attunement Colour", true, desc = "Colours a demon by its current attunement.").withDependency { slayer }
    private val bossColor by ColorSetting("Boss", Color(0xFFFF5A2D.toInt()), true, desc = "The box colour for a slayer boss.").withDependency { slayer }
    private val quaziiColor by ColorSetting("Quazii", Color(0xFFB05CFF.toInt()), true, desc = "The box colour for Quazii.").withDependency { slayer }
    private val typhoeusColor by ColorSetting("Typhoeus", Color(0xFFFFB03A.toInt()), true, desc = "The box colour for Typhoeus.").withDependency { slayer }
    private val seraphColor by ColorSetting("Voidgloom", Color(0xFFB14CFF.toInt()), true, desc = "The box colour for the Voidgloom Seraph.").withDependency { slayer }
    private val bloodfiendColor by ColorSetting("Bloodfiend", Color(0xFF8A0303.toInt()), true, desc = "The box colour for the Riftstalker Bloodfiend.").withDependency { slayer }
    private val tracers by BooleanSetting("Tracers", false, desc = "Draws a line from you to each box.")
    private val labels by BooleanSetting("Labels", true, desc = "Writes the name and the boss's health over its box.")
    private val throughWalls by BooleanSetting("Through Walls", true, desc = "Draws the box through walls.")
    private val range by NumberSetting("Range", 60.0, 10.0..120.0, 5.0, desc = "How far away a mob can be and still be boxed.", unit = "m")

    init {
        on<RenderExtractEvent> {
            val self = mc.player ?: return@on
            val level = mc.level ?: return@on
            if (mc.gui.hud.isHidden) return@on
            val done = HashSet<Int>()
            val depth = !throughWalls
            if (slayer) {
                val shield = SlayerBoss.attunement()
                for (sighting in SlayerBoss.sightings()) {
                    if (onlyMine && !sighting.mine()) continue
                    val body = sighting.body()
                    if (self.distanceTo(body) > range) continue
                    val worn = if (sighting.part() == SlayerBoss.Part.BLOODFIEND) null else shield
                    val colour = colourOf(sighting.part(), worn)
                    drawStyledBox(body.boundingBox, colour, BoxStyle.OUTLINE, depth)
                    if (tracers) drawTracer(body.boundingBox.center, colour, depth, 1.5f)
                    if (labels) {
                        val health = if (sighting.known()) " §c${sighting.health().toInt()}§7/§c${sighting.maxHealth().toInt()}" else ""
                        val immune = if (sighting.immune()) " §8IMMUNE" else ""
                        drawText("§f${sighting.part().wireName()} ${sighting.tier()}$health$immune", body.position().add(0.0, body.bbHeight + 0.5, 0.0), 1f, depth)
                    }
                    done.add(body.id)
                }
            }
            val list = mobs.split(",").map { it.trim().lowercase() }.filter { it.isNotEmpty() }
            if (list.isEmpty()) return@on
            val words = list.map { it.replace('_', ' ') }
            for (entity in level.entitiesForRendering()) {
                val (body, text) = matchOf(entity, list, words) ?: continue
                if (body === self || !done.add(body.id) || self.distanceTo(body) > range) continue
                drawStyledBox(body.boundingBox, listColor, BoxStyle.OUTLINE, depth)
                if (tracers) drawTracer(body.boundingBox.center, listColor, depth, 1.5f)
                if (labels) drawText(text, body.position().add(0.0, body.bbHeight + 0.5, 0.0), 1f, depth)
            }
        }
    }

    /** A listed mob, or the mob under a listed nametag: SkyBlock puts the name on a stand one id above the body. */
    private fun matchOf(entity: Entity, list: List<String>, words: List<String>): Pair<LivingEntity, String>? {
        if (entity is ArmorStand) {
            if (!matchNames) return null
            val name = entity.customName?.string?.noControlCodes ?: return null
            if (words.none { it in name.lowercase() }) return null
            val below = mc.level?.getEntity(entity.id - 1) as? LivingEntity ?: return null
            if (below is Player || below is ArmorStand) return null
            return below to name
        }
        if (entity !is LivingEntity || entity is Player) return null
        val id = BuiltInRegistries.ENTITY_TYPE.getKey(entity.type).path
        if (id in list) return entity to entity.displayName.string
        val name = entity.customName?.string?.noControlCodes ?: return null
        return if (matchNames && words.any { it in name.lowercase() }) entity to name else null
    }

    private fun colourOf(part: SlayerBoss.Part, worn: SlayerBoss.Attunement?): Color {
        if (shieldColor && worn != null && part.shields(worn)) return Color(worn.argb())
        return when (part) {
            SlayerBoss.Part.QUAZII -> quaziiColor
            SlayerBoss.Part.TYPHOEUS -> typhoeusColor
            SlayerBoss.Part.SERAPH -> seraphColor
            SlayerBoss.Part.BLOODFIEND -> bloodfiendColor
            else -> bossColor
        }
    }

    private fun addLooked() {
        val living = (mc.hitResult as? EntityHitResult)?.entity as? LivingEntity
        if (living == null || living is Player) return ashyMessage("Look at a mob first.")
        val id = BuiltInRegistries.ENTITY_TYPE.getKey(living.type).path
        val current = mobs.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        if (id in current) return ashyMessage("$id is already on the list.")
        mobs = (current + id).joinToString(", ")
        ashyMessage("Added $id.")
    }
}
