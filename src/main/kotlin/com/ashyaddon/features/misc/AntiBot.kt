package com.ashyaddon.features.misc

import com.ashyaddon.Categories
import com.ashyaddon.utils.ashyMessage
import com.odtheking.odin.clickgui.settings.impl.ActionSetting
import com.odtheking.odin.clickgui.settings.impl.BooleanSetting
import com.odtheking.odin.features.Module
import net.minecraft.core.component.DataComponents
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack

/** Ashfall's bot and team checks were lost with the dump; these are rebuilt from the setting descriptions. */
object AntiBot : Module(
    name = "(A) Anti Bot",
    category = Categories.MISC,
    description = "Makes ESP and auras ignore NPCs and your teammates."
) {
    private val tabList by BooleanSetting("Tab List", true, desc = "Treats anyone missing from the tab list as fake. Turn it off in modes that hide players from tab.")
    private val names by BooleanSetting("Names", true, desc = "Treats names a real account can't have, like ones with spaces, as fake.")
    private val bait by BooleanSetting("Bait", false, desc = "Treats a red-named player with no team who is holding an item as fake. Some servers plant one of those to see who swings at it.")
    private val scoreboardTeam by BooleanSetting("Same Team", true, desc = "Players the server puts on your team count as teammates.")
    private val nameColour by BooleanSetting("Name Colour", true, desc = "Players whose name is the same colour as yours count as teammates.")
    private val armourColour by BooleanSetting("Armour Colour", true, desc = "Players whose dyed armour is the same colour as yours count as teammates, like team armour in Bed Wars.")
    private val showPlayers by ActionSetting("Show Players", desc = "Lists the players near you in chat, with whether each counts as fake or as a teammate, and why.") { listPlayers() }

    private val VALID_NAME = Regex("^[A-Za-z0-9_]{3,16}$")

    @JvmStatic
    fun isBot(player: Player): Boolean = enabled && reason(player) != null

    private fun reason(player: Player): String? {
        val name = player.gameProfile.name
        if (names && !VALID_NAME.matches(name)) return "bad name"
        if (tabList && mc.connection?.getPlayerInfo(player.uuid) == null) return "not in tab"
        if (bait && player.team == null && player.teamColor == 0xFF5555 && !player.mainHandItem.isEmpty) return "bait"
        return null
    }

    fun isEnemy(player: Player): Boolean = !player.isSpectator && player.isAlive && !isBot(player) && !isTeammate(player)

    @JvmStatic
    fun isTeammate(player: Player): Boolean {
        val self = mc.player ?: return false
        if (player === self) return false
        if (!enabled) return player.isCurrentlyGlowing && self.isCurrentlyGlowing
        if (scoreboardTeam && self.team != null && self.isAlliedTo(player)) return true
        if (nameColour && self.team?.color != null && self.team?.color == player.team?.color) return true
        if (armourColour) {
            val mine = dye(self.getItemBySlot(EquipmentSlot.CHEST))
            if (mine != null && mine == dye(player.getItemBySlot(EquipmentSlot.CHEST))) return true
        }
        return false
    }

    private fun dye(stack: ItemStack): Int? = stack.get(DataComponents.DYED_COLOR)?.rgb()

    private fun listPlayers() {
        val self = mc.player ?: return
        val level = mc.level ?: return
        if (!enabled) ashyMessage("Anti Bot is off, so nothing is filtered and only glowing players count as teammates.")
        val near = level.players().filter { it !== self && self.distanceToSqr(it) <= 4096.0 }
        if (near.isEmpty()) return ashyMessage("Nobody near you.")
        for (player in near) {
            val fake = if (enabled) reason(player) else null
            val verdict = if (fake != null) "fake ($fake)" else if (isTeammate(player)) "teammate" else "player"
            ashyMessage("${player.gameProfile.name}: $verdict")
        }
    }
}
