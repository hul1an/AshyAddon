package com.ashyaddon.features.render

import com.mojang.blaze3d.platform.InputConstants
import com.odtheking.odin.clickgui.settings.impl.BooleanSetting
import com.odtheking.odin.clickgui.settings.impl.KeybindSetting
import com.odtheking.odin.features.Category
import com.odtheking.odin.features.Module
import com.odtheking.odin.features.ModuleManager
import com.odtheking.odin.utils.Color
import com.odtheking.odin.utils.render.roundedRect
import com.odtheking.odin.utils.render.text
import net.minecraft.client.gui.GuiGraphicsExtractor

object Keybinds : Module(
    name = "(A) Keybinds",
    category = Category.RENDER,
    description = "Your bound module keys, on screen."
) {
    private val showUnbound by BooleanSetting("Show Unbound", false, desc = "Also lists modules with no key on them.")
    private val showHeader by BooleanSetting("Show Header", true, desc = "Shows the list's title.")

    private const val PAD = 6
    private const val ROW_H = 12
    private const val GAP = 14

    private val hud by HUD("Keybinds", "Lists every module with a key and whether it's on.", example = { draw() }) { draw() }

    private fun GuiGraphicsExtractor.draw(): Pair<Int, Int> {
        val rows = ModuleManager.modules.values.filter { showUnbound || bound(it) != null }.sortedBy { it.name }
        if (rows.isEmpty()) return 0 to 0
        val widest = maxOf(
            rows.maxOf { mc.font.width(it.name) + mc.font.width(label(it)) + GAP },
            if (showHeader) mc.font.width("KEYBINDS") else 0
        )
        val width = widest + PAD * 2
        val headerH = if (showHeader) ROW_H + 2 else 0
        val height = headerH + rows.size * ROW_H + PAD
        roundedRect(0, 0, width, height, 0x8C000000.toInt(), 4f)
        if (showHeader) {
            text("KEYBINDS", PAD, 4, Color(0xFFB0B0B0.toInt()))
            fill(PAD, headerH - 1, width - PAD, headerH, 0x27FFFFFF)
        }
        var y = headerH + 3
        for (module in rows) {
            text(module.name, PAD, y, if (module.enabled) Color(0xFFFFFFFF.toInt()) else Color(0xFF8A8A8A.toInt()))
            val key = label(module)
            text(key, width - PAD - mc.font.width(key), y, Color(0xFFE6E6E6.toInt()))
            y += ROW_H
        }
        return width to height
    }

    private fun bound(module: Module): InputConstants.Key? =
        (module.settings["Keybind"] as? KeybindSetting)?.value?.takeIf { it != InputConstants.UNKNOWN }

    private fun label(module: Module) = bound(module)?.displayName?.string ?: "-"
}
