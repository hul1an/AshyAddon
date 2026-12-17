package com.ashyaddon.features.render

import com.ashyaddon.events.TickStartEvent
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Category
import com.odtheking.odin.features.Module
import net.minecraft.world.effect.MobEffectInstance
import net.minecraft.world.effect.MobEffects

/** A client-side night vision that never runs out; also strips Darkness. */
object Fullbright : Module(
    name = "(A) Fullbright",
    category = Category.RENDER,
    description = "No more darkness."
) {
    private const val DURATION = 1000
    // topped up before vanilla's flicker in the last 200 ticks
    private const val REFRESH_UNDER = 900

    init {
        on<TickStartEvent> { apply() }
    }

    override fun onEnable() {
        apply()
        super.onEnable()
    }

    override fun onDisable() {
        mc.player?.removeEffect(MobEffects.NIGHT_VISION)
        super.onDisable()
    }

    private fun apply() {
        val player = mc.player ?: return
        val current = player.getEffect(MobEffects.NIGHT_VISION)
        if (current == null || current.endsWithin(REFRESH_UNDER)) player.forceAddEffect(MobEffectInstance(MobEffects.NIGHT_VISION, DURATION, 0, false, false), null)
        if (player.hasEffect(MobEffects.DARKNESS)) player.removeEffect(MobEffects.DARKNESS)
    }
}
