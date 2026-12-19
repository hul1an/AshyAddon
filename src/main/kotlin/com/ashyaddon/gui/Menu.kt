package com.ashyaddon.gui

import com.ashyaddon.Categories
import com.mojang.blaze3d.platform.InputConstants
import com.odtheking.odin.clickgui.settings.impl.BooleanSetting
import com.odtheking.odin.clickgui.settings.impl.NumberSetting
import com.odtheking.odin.clickgui.settings.impl.SelectorSetting
import com.odtheking.odin.features.Module
import net.minecraft.client.input.KeyEvent

/** The menu's own options. Its keybind is the key that opens the menu. */
object Menu : Module(
    name = "(A) Menu",
    key = InputConstants.KEY_DELETE,
    category = Categories.MISC,
    description = "How this menu looks and what opens it."
) {
    // picked from the theme cards
    private val themeSetting = SelectorSetting("Theme", AshTheme.ASH, desc = "Which colour theme the menu uses.").also { it.hide() }
    var theme by themeSetting
    val scale by NumberSetting("Scale", 100f, 50.0..150.0, 5.0, desc = "How big this menu is drawn. Minecraft's GUI scale doesn't change it.", unit = "%")
    val backgroundBlur by BooleanSetting("Background Blur", true, desc = "Blurs the game behind this menu.")
    val indicatorLine by BooleanSetting("Indicator Line", true, desc = "Shows a coloured bar beside the category you're on.")
    val changedDots by BooleanSetting("Changed Dots", true, desc = "Shows a dot beside every setting you've changed from its default.")
    val moduleTips by BooleanSetting("Feature Descriptions", true, desc = "Shows what a feature does when you hover over it.")
    val settingTips by BooleanSetting("Setting Descriptions", true, desc = "Shows what a setting does when you hover over it.")
    val rememberPlace by BooleanSetting("Remember Place", true, desc = "Reopens the menu where you left it, with the same page and open settings.")
    val reducedMotion by BooleanSetting("Reduced Motion", false, desc = "Shortens animations and stops the drifting particles.")

    fun opensWith(event: KeyEvent) = keybind?.value == InputConstants.getKey(event)

    override fun onKeybind() {
        mc.gui.setScreen(AshyScreen)
    }

    // switching it on from a command or a keybind shortcut opens the menu too
    override fun onEnable() {
        toggle()
        mc.gui.setScreen(AshyScreen)
    }
}
