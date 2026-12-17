package com.ashyaddon.features.macros

import com.ashyaddon.Categories
import com.mojang.blaze3d.platform.InputConstants
import com.odtheking.odin.clickgui.settings.RenderableSetting.Companion.withDependency
import com.odtheking.odin.clickgui.settings.impl.KeybindSetting
import com.odtheking.odin.clickgui.settings.impl.NumberSetting
import com.odtheking.odin.clickgui.settings.impl.StringSetting
import com.odtheking.odin.features.Module
import com.odtheking.odin.utils.sendCommand

object KeybindShortcuts : Module(
    name = "(A) Keybind Shortcuts",
    category = Categories.MACROS,
    description = "Runs whichever command you want on a key."
) {
    private const val MAX_ROWS = 10
    private val rows by NumberSetting("Rows", 3, 1..MAX_ROWS, 1, desc = "How many key-and-command rows to show.")

    private val commands = (1..MAX_ROWS).map { i ->
        StringSetting("Command $i", "", 256, desc = "The command this key runs, with or without the slash.", placeholder = "warp dungeon_hub")
            .withDependency { rows >= i }
    }

    init {
        for (i in 1..MAX_ROWS) {
            registerSetting(commands[i - 1])
            val key = KeybindSetting("Key $i", InputConstants.UNKNOWN, desc = "Runs command $i.").withDependency { rows >= i }
            key.onPress = { if (enabled) run(commands[i - 1].value) }
            registerSetting(key)
        }
    }

    private fun run(text: String) {
        val command = text.trim().removePrefix("/")
        if (command.isNotEmpty() && mc.player != null) sendCommand(command)
    }
}
