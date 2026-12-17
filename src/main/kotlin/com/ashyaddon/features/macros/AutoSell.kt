package com.ashyaddon.features.macros

import com.ashyaddon.Categories
import com.ashyaddon.events.TickStartEvent
import com.ashyaddon.utils.InvActions
import com.odtheking.odin.clickgui.settings.impl.BooleanSetting
import com.odtheking.odin.clickgui.settings.impl.NumberSetting
import com.odtheking.odin.clickgui.settings.impl.StringSetting
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Module
import com.odtheking.odin.utils.noControlCodes
import net.minecraft.core.component.DataComponents
import net.minecraft.world.inventory.ContainerInput

/** Only clicks items whose lore offers "Click to sell", so it can't act outside a sell menu. */
object AutoSell : Module(
    name = "(A) Auto Sell",
    category = Categories.MACROS,
    description = "Sells useless dungeon items when you open the sell menu."
) {
    private val dungeonItems by BooleanSetting("Dungeon Items", true, desc = "Sells items whose type says Dungeon, like a Rare Dungeon Sword. Turn it off to sell only what is on the sell list.")
    private val sellList by StringSetting("Sell List", "", 256, desc = "Other items it is allowed to sell, by name, comma separated.", placeholder = "")
    private val protectList by StringSetting("Protect List", "", 256, desc = "Items it must never sell, comma separated, on top of the built-in protections.", placeholder = "")
    private val delay by NumberSetting("Delay", 100, 100..200, 50, desc = "How long to wait between one sale and the next.", unit = "ms")

    private const val COOLDOWN_MS = 500L
    private val DUNGEON_TYPE = Regex("\\b(?:COMMON|UNCOMMON|RARE|EPIC|LEGENDARY|MYTHIC|DIVINE|SPECIAL|SUPREME|ULTIMATE|ADMIN)\\b.*\\bDUNGEON\\b")
    private val PROTECTED = setOf(
        "spirit mask", "aspect of the void", "etherwarp conduit", "aspect of the end", "infinileap", "spirit leap", "spirit sceptre",
        "spirit bow", "spirit boots", "bonzo's staff", "jerry-chine gun", "livid dagger", "shadow fury", "giant's sword", "necron's blade",
        "hyperion", "valkyrie", "scylla", "astraea", "juju shortbow", "terminator", "wither cloak sword", "ice spray wand"
    )
    private val ALWAYS_SELL = setOf(
        "enchanted rotten flesh", "enchanted bone", "healing viii splash potion", "young dragon fragment", "holy dragon fragment", "unstable dragon fragment"
    )

    private var tickCounter = 0
    private val clickCooldowns = HashMap<Int, Long>()

    init {
        on<TickStartEvent> {
            val self = mc.player ?: return@on
            if (mc.gui.screen() == null) return@on
            val menu = self.containerMenu
            if (++tickCounter % maxOf(1, delay / 50) != 0) return@on
            val sellWords = split(sellList)
            val extraProtect = split(protectList)
            val now = System.currentTimeMillis()
            for (slot in menu.slots) {
                val stack = slot.item
                if (stack.isEmpty) continue
                val clicked = clickCooldowns[slot.index]
                if (clicked != null && now - clicked < COOLDOWN_MS) continue
                val lore = stack.get(DataComponents.LORE)?.lines()?.map { it.string.noControlCodes } ?: continue
                if (!shouldSell(stack.hoverName.string.noControlCodes, lore, sellWords, extraProtect)) continue
                clickCooldowns[slot.index] = now
                InvActions.click(menu.containerId, slot.index, 0, ContainerInput.PICKUP)
                return@on
            }
        }
    }

    private fun shouldSell(name: String, lore: List<String>, sellWords: List<String>, extraProtect: List<String>): Boolean {
        if (lore.none { "click to sell" in it.lowercase() }) return false
        val lower = name.lowercase()
        if (PROTECTED.any { it in lower } || extraProtect.any { it in lower }) return false
        return (dungeonItems && lore.any { DUNGEON_TYPE.containsMatchIn(it.uppercase()) }) || sellWords.any { it in lower } || lower.trim() in ALWAYS_SELL
    }

    private fun split(text: String) = text.split(",").map { it.trim().lowercase() }.filter { it.isNotEmpty() }

    override fun onEnable() {
        super.onEnable()
        tickCounter = 0
        clickCooldowns.clear()
    }
}
