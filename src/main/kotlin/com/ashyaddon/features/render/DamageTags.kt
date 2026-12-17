package com.ashyaddon.features.render

import com.ashyaddon.events.WorldChangeEvent
import com.ashyaddon.events.TickStartEvent
import com.ashyaddon.features.misc.AntiBot
import com.odtheking.odin.clickgui.settings.impl.BooleanSetting
import com.odtheking.odin.clickgui.settings.impl.NumberSetting
import com.odtheking.odin.events.RenderExtractEvent
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Category
import com.odtheking.odin.features.Module
import com.odtheking.odin.utils.render.drawText
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.decoration.ArmorStand
import net.minecraft.world.entity.player.Player
import net.minecraft.world.phys.Vec3
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** Watches every nearby entity's health; each change floats up from where it happened. */
object DamageTags : Module(
    name = "(A) Damage Tags",
    category = Category.RENDER,
    description = "Floats the damage numbers of every hit you see."
) {
    private val length by NumberSetting("Length", 1.0, 0.3..3.0, 0.1, desc = "How long each number stays up.", unit = "s")
    private val scale by NumberSetting("Scale", 1.0, 0.5..2.0, 0.1, desc = "How big the numbers are.", unit = "x")
    private val showHeal by BooleanSetting("Show Heals", true, desc = "Also shows health coming back, in green.")
    private val showMobs by BooleanSetting("Show Mobs", true, desc = "Also shows damage on mobs, not only on players.")
    private val hearts by BooleanSetting("Hearts", false, desc = "Counts in hearts instead of health points, so a full hit reads 2 rather than 4.")
    private val coloured by BooleanSetting("Colour By Size", true, desc = "Yellow for a light hit, orange for a solid one, red for a heavy one or a kill. Off is all white.")

    private const val RANGE_SQ = 2500.0
    private const val SPREAD_MIN = 0.15
    private const val SPREAD_MAX = 0.65
    private const val DROP_MIN = 0.1
    private const val DROP_MAX = 0.45
    private const val RISE_MIN = 0.35
    private const val RISE_MAX = 0.7

    private class Tag(val text: String, val at: Vec3, val rise: Double, val born: Long)

    private val lastHealth = HashMap<Int, Float>()
    private val tags = ArrayList<Tag>()

    init {
        on<TickStartEvent> {
            val self = mc.player ?: return@on
            val level = mc.level ?: return@on
            val now = System.currentTimeMillis()
            for (entity in level.entitiesForRendering()) {
                if (entity !is LivingEntity || entity === self || entity is ArmorStand || self.distanceToSqr(entity) > RANGE_SQ) continue
                if (if (entity is Player) AntiBot.isBot(entity) else !showMobs) continue
                val health = entity.health + entity.absorptionAmount
                val last = lastHealth[entity.id]
                if (last != null && health != last) {
                    val delta = health - last
                    if (delta < 0f || showHeal) tags.add(tag(delta, entity.eyePosition, delta < 0f && entity.deathTime > 0, now))
                }
                if (entity.deathTime > 0) lastHealth.remove(entity.id) else lastHealth[entity.id] = health
            }
            val life = (length * 1000).toLong()
            tags.removeIf { now - it.born > life }
        }

        on<RenderExtractEvent> {
            if (mc.gui.hud.isHidden) return@on
            val now = System.currentTimeMillis()
            val life = (length * 1000).toLong()
            for (tag in tags) {
                val progress = ((now - tag.born).toDouble() / life).coerceIn(0.0, 1.0)
                // ease out
                val rise = tag.rise * (1.0 - (1.0 - progress) * (1.0 - progress))
                drawText(tag.text, tag.at.add(0.0, rise, 0.0), scale.toFloat(), false)
            }
        }

        on<WorldChangeEvent> {
            lastHealth.clear()
            tags.clear()
        }
    }

    private fun tag(delta: Float, eye: Vec3, kill: Boolean, now: Long): Tag {
        val amount = abs(delta) / if (hearts) 2f else 1f
        val number = if (amount >= 10f || amount == amount.toInt().toFloat()) "%.0f".format(amount) else "%.1f".format(amount)
        val colour = when {
            !coloured -> "§f"
            delta > 0f -> "§a"
            kill || abs(delta) >= 8f -> "§c"
            abs(delta) >= 4f -> "§6"
            else -> "§e"
        }
        val angle = Math.random() * Math.PI * 2
        val spread = between(SPREAD_MIN, SPREAD_MAX)
        val at = eye.add(cos(angle) * spread, -between(DROP_MIN, DROP_MAX), sin(angle) * spread)
        return Tag(colour + (if (delta > 0f) "+" else "") + number, at, between(RISE_MIN, RISE_MAX), now)
    }

    private fun between(low: Double, high: Double) = low + (high - low) * Math.random()

    override fun onDisable() {
        super.onDisable()
        lastHealth.clear()
        tags.clear()
    }
}
