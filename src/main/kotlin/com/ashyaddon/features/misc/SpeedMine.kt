package com.ashyaddon.features.misc

import com.ashyaddon.Categories
import com.odtheking.odin.clickgui.settings.impl.NumberSetting
import com.odtheking.odin.features.Module
import com.odtheking.odin.utils.skyblock.LocationUtils

/** Off on SkyBlock, which has its own mining speed and punishes early breaks. */
object SpeedMine : Module(
    name = "(A) Speed Mine",
    category = Categories.MISC,
    description = "Breaks blocks before they are fully mined. Breaking early is a ban risk."
) {
    private val progress by NumberSetting("Progress", 75, 70..100, 1, desc = "How far through a block you break it. Lower breaks sooner; 100 is normal.", unit = "%")
    private val rebreakDelay by NumberSetting("Rebreak Delay", 5, 0..5, 1, desc = "How long to wait before starting the next block. Lower chains blocks faster and is the part most likely to be noticed.", unit = "t")

    private fun active() = enabled && !LocationUtils.isInSkyblock

    @JvmStatic
    fun scale(perTick: Float): Float = if (active() && perTick > 0f) perTick / (progress / 100f) else perTick

    @JvmStatic
    fun rebreakDelay(vanilla: Int): Int = if (active() && mc.player?.abilities?.instabuild == false) rebreakDelay else vanilla
}
