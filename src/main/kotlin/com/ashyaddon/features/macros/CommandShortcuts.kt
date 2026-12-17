package com.ashyaddon.features.macros

import com.ashyaddon.Categories
import com.ashyaddon.utils.ashyMessage
import com.odtheking.odin.clickgui.settings.RenderableSetting.Companion.withDependency
import com.odtheking.odin.clickgui.settings.impl.NumberSetting
import com.odtheking.odin.clickgui.settings.impl.StringSetting
import com.odtheking.odin.features.Module
import com.odtheking.odin.utils.sendCommand
import net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents

/** A shortcut steps aside if a server or client command with its name turns up, and never runs another shortcut. */
object CommandShortcuts : Module(
    name = "(A) Command Shortcuts",
    category = Categories.MACROS,
    description = "Give commands shorter names."
) {
    private const val MAX_ROWS = 10
    private val rows by NumberSetting("Rows", 3, 1..MAX_ROWS, 1, desc = "How many shortcut rows to show.")

    private val aliases = ArrayList<StringSetting>()
    private val commands = ArrayList<StringSetting>()

    init {
        for (i in 1..MAX_ROWS) {
            aliases += StringSetting("Alias $i", "", 64, desc = "The short name to type, such as /f7.", placeholder = "/f7").withDependency { rows >= i }
            commands += StringSetting("Command $i", "", 256, desc = "The full command to run, such as /joininstance catacombs_floor_seven.", placeholder = "/joininstance catacombs_floor_seven")
                .withDependency { rows >= i }
            registerSetting(aliases.last())
            registerSetting(commands.last())
        }
        ClientSendMessageEvents.ALLOW_COMMAND.register { command -> !handle(command) }
    }

    private fun root(text: String) = text.trim().removePrefix("/").substringBefore(' ').lowercase()

    /** Runs the shortcut [typed] names, if any; true when it took the command. */
    private fun handle(typed: String): Boolean {
        if (!enabled) return false
        val alias = root(typed)
        val index = (0 until MAX_ROWS).firstOrNull { root(aliases[it].value) == alias && alias.isNotEmpty() && commands[it].value.isNotBlank() } ?: return false
        if (occupied(alias)) {
            ashyMessage("/$alias is a server or client command now, skipped that shortcut.")
            return false
        }
        val target = commands[index].value.trim()
        if ((0 until MAX_ROWS).any { root(aliases[it].value) == root(target) && aliases[it].value.isNotBlank() }) {
            ashyMessage("Shortcuts cannot run other shortcuts.")
            return true
        }
        val extra = typed.trim().substringAfter(' ', "")
        sendCommand(target.removePrefix("/") + if (extra.isNotBlank()) " $extra" else "")
        return true
    }

    private fun occupied(alias: String): Boolean {
        val dispatcher = mc.player?.connection?.commands ?: return false
        return dispatcher.root.children.any { it.name.equals(alias, true) }
    }
}
