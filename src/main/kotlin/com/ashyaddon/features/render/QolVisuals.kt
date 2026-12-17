package com.ashyaddon.features.render

import com.odtheking.odin.clickgui.settings.impl.BooleanSetting
import com.odtheking.odin.clickgui.settings.impl.NumberSetting
import com.odtheking.odin.features.Category
import com.odtheking.odin.features.Module
import net.minecraft.core.particles.ParticleOptions
import net.minecraft.core.particles.ParticleTypes

object QolVisuals : Module(
    name = "(A) QoL Visuals",
    category = Category.RENDER,
    description = "Hides explosions, fire and other Skyblock clutter."
) {
    private val explosions by BooleanSetting("No Explosions", true, desc = "Hides explosion effects.")
    private val fireOverlay by BooleanSetting("No Fire Overlay", true, desc = "Hides the fire covering your screen while you're burning.")
    private val burningEntities by BooleanSetting("No Burning Entities", false, desc = "Hides the flames drawn on burning mobs and players.")
    private val inBlockOverlay by BooleanSetting("See Out Of Blocks", false, desc = "Lets you see out when your head is inside a block.")
    private val potionSwirls by BooleanSetting("No Potion Swirls", true, desc = "Hides the swirls potions put around you.")
    private val fireworks by BooleanSetting("No Fireworks", false, desc = "Hides firework effects.")
    private val portals by BooleanSetting("No Portal & Enchant Glyphs", false, desc = "Hides the drifting portal and enchanting-table symbols.")
    private val smoke by BooleanSetting("No Smoke", false, desc = "Hides smoke particles.")
    private val splashes by BooleanSetting("No Potion Splashes", false, desc = "Hides the cloud a thrown potion makes.")
    private val blockBreak by BooleanSetting("No Block Break Particles", false, desc = "Hides the particles from mining and breaking blocks.")
    private val fog by BooleanSetting("No Fog", false, desc = "Removes the distance fog on islands.")
    private val damageTilt by BooleanSetting("No Damage Tilt", false, desc = "Stops the camera lurching when you take a hit.")
    private val nameTagRange by NumberSetting("Name Tag Range", 64.0, 4.0..64.0, 1.0, desc = "How far away mob names are still shown. Lower can help FPS in busy rooms.", unit = " blocks")
    private val armorStandRange by NumberSetting("Armor Stand Range", 0.0, 0.0..128.0, 4.0, desc = "How far away the invisible stands holding mob names still render. 0 uses the game's default.", unit = " blocks")

    @JvmStatic
    fun hides(options: ParticleOptions): Boolean {
        if (!enabled) return false
        return when (options.type) {
            ParticleTypes.EXPLOSION, ParticleTypes.EXPLOSION_EMITTER -> explosions
            ParticleTypes.ENTITY_EFFECT -> potionSwirls
            ParticleTypes.FIREWORK, ParticleTypes.FLASH -> fireworks
            ParticleTypes.PORTAL, ParticleTypes.REVERSE_PORTAL, ParticleTypes.ENCHANT -> portals
            ParticleTypes.SMOKE, ParticleTypes.LARGE_SMOKE, ParticleTypes.WHITE_SMOKE, ParticleTypes.CAMPFIRE_COSY_SMOKE, ParticleTypes.CAMPFIRE_SIGNAL_SMOKE -> smoke
            ParticleTypes.SPLASH, ParticleTypes.EFFECT, ParticleTypes.INSTANT_EFFECT -> splashes
            ParticleTypes.BLOCK, ParticleTypes.BLOCK_CRUMBLE -> blockBreak
            else -> false
        }
    }

    @JvmStatic fun hidesBlockBreak() = enabled && blockBreak
    @JvmStatic fun hidesFireOverlay() = enabled && fireOverlay
    @JvmStatic fun seesOutOfBlocks() = enabled && inBlockOverlay
    @JvmStatic fun hidesEntityFire() = enabled && burningEntities
    @JvmStatic fun hidesFog() = enabled && fog
    @JvmStatic fun hidesDamageTilt() = enabled && damageTilt

    @JvmStatic
    fun nameTagRangeSq(): Double = if (!enabled || nameTagRange >= 64.0) Double.MAX_VALUE else nameTagRange * nameTagRange

    @JvmStatic
    fun armorStandRangeSq(): Double = if (!enabled || armorStandRange <= 0.0) Double.MAX_VALUE else armorStandRange * armorStandRange
}
