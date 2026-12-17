package com.ashyaddon.features.rift

import com.ashyaddon.Categories
import com.ashyaddon.events.TickStartEvent
import com.ashyaddon.utils.NickLookups
import com.odtheking.odin.clickgui.settings.RenderableSetting.Companion.withDependency
import com.odtheking.odin.clickgui.settings.impl.BooleanSetting
import com.odtheking.odin.events.MessageEvent
import com.odtheking.odin.events.RenderExtractEvent
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Module
import com.odtheking.odin.utils.Color
import com.odtheking.odin.utils.noControlCodes
import com.odtheking.odin.utils.render.BoxStyle
import com.odtheking.odin.utils.render.drawStyledBox
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry
import net.minecraft.core.component.DataComponents
import net.minecraft.network.chat.Component
import net.minecraft.resources.Identifier
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.ai.attributes.Attributes
import net.minecraft.world.entity.decoration.ArmorStand
import net.minecraft.world.entity.monster.Silverfish

object InfestedAura : Module(
    name = "(A) Infested Aura",
    category = Categories.RIFT,
    description = "Holding the Turbomax Vacuum, turns to the nearest vermin round the Infested House and vacuums it, one at a time."
) {
    private enum class Vermin(val label: String, val colour: Color) {
        SILVERFISH("Silverfish", Color(0xFFB4B4C0.toInt())),
        FLY("Flies", Color(0xFF6B4423.toInt())),
        SPIDER("Spiders", Color(0xFF7A0C0C.toInt()));
        fun next() = entries[(ordinal + 1) % entries.size]
    }

    private val swapOnClick by BooleanSetting("Swap On Click", false, desc = "Goes after one kind at a time. Left click with the vacuum to switch; the kind being caught shows under the crosshair.")
    private val silverfish by BooleanSetting("Silverfish", true, desc = "Catches silverfish.").withDependency { !swapOnClick }
    private val flies by BooleanSetting("Flies", true, desc = "Catches flies.").withDependency { !swapOnClick }
    private val spiders by BooleanSetting("Spiders", true, desc = "Catches spiders.").withDependency { !swapOnClick }

    private val CAUGHT = Regex("You vacuumed a (Silverfish|Spider|Fly)!")
    private const val SPIDER_SKIN = "8fdf62d4e03ca594c8cd21dd175327f1cf77c4bc057a0959603d83a68ba27008"
    private const val FLY_SKIN = "7eefcb90c1030cbaff62790e690158fd18639cca5fe1f72442bd9efd5aaf422a"
    private const val ESP_RANGE = 48.0
    private var selected = Vermin.SILVERFISH
    private var wasAttacking = false

    private val aura = object : RiftAura("TURBOMAX_VACUUM") {
        override fun isTarget(entity: Entity) = wanted(vermin(entity))
    }

    init {
        on<TickStartEvent> {
            aura.tick()
            val attacking = mc.options.keyAttack.isDown
            if (swapOnClick && aura.held && attacking && !wasAttacking) {
                selected = selected.next()
                aura.release()
            }
            wasAttacking = attacking
        }
        on<MessageEvent.Chat> {
            if (CAUGHT.matches(message.noControlCodes.trim())) aura.release()
        }
        on<RenderExtractEvent> {
            val self = mc.player ?: return@on
            if (!aura.held || mc.gui.hud.isHidden) return@on
            for (entity in mc.level?.getEntities(self, self.boundingBox.inflate(ESP_RANGE)) { aura.isTarget(it) } ?: return@on) {
                drawStyledBox(entity.boundingBox, vermin(entity)?.colour ?: continue, BoxStyle.OUTLINE, false)
            }
        }
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("ashyaddon", "infested_aura_kind")) { graphics, _ ->
            if (!enabled || !swapOnClick || !aura.held || mc.gui.screen() != null) return@addLast
            val text = Component.literal(selected.label)
            val width = mc.font.width(text)
            val pose = graphics.pose()
            pose.pushMatrix()
            pose.translate(graphics.guiWidth() / 2f, graphics.guiHeight() / 2f + 16f)
            pose.scale(2f, 2f)
            graphics.text(mc.font, text, -width / 2, 0, -1, true)
            pose.popMatrix()
        }
    }

    override fun onDisable() {
        aura.standDown()
        super.onDisable()
    }

    private fun vermin(entity: Entity): Vermin? = when (entity) {
        is Silverfish -> if (entity.getAttributeBaseValue(Attributes.MAX_HEALTH) == 8.0) Vermin.SILVERFISH else null
        is ArmorStand -> when (wornSkin(entity)) {
            SPIDER_SKIN -> Vermin.SPIDER
            FLY_SKIN -> Vermin.FLY
            else -> null
        }
        else -> null
    }

    private fun wanted(kind: Vermin?) = when {
        kind == null -> false
        swapOnClick -> kind == selected
        else -> when (kind) {
            Vermin.SILVERFISH -> silverfish
            Vermin.FLY -> flies
            Vermin.SPIDER -> spiders
        }
    }

    fun wornSkin(stand: ArmorStand): String? =
        stand.getItemBySlot(EquipmentSlot.HEAD).get(DataComponents.PROFILE)?.partialProfile()?.properties()?.get("textures")?.let { NickLookups.skinHash(it) }
}
