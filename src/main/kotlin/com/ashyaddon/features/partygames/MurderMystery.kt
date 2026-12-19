package com.ashyaddon.features.partygames

import com.ashyaddon.Categories
import com.ashyaddon.events.WorldChangeEvent
import com.ashyaddon.utils.ScoreboardUtils
import com.odtheking.odin.clickgui.settings.impl.BooleanSetting
import com.odtheking.odin.clickgui.settings.impl.ColorSetting
import com.odtheking.odin.clickgui.settings.impl.StringSetting
import com.odtheking.odin.events.RenderExtractEvent
import com.odtheking.odin.events.TickEvent
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Module
import com.odtheking.odin.utils.Color
import com.odtheking.odin.utils.noControlCodes
import com.odtheking.odin.utils.render.BoxStyle
import com.odtheking.odin.utils.render.drawStyledBox
import com.odtheking.odin.utils.render.drawText
import java.util.UUID
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items

/** Roles from what each player holds: a bow is the detective, any of Hypixel's knife skins is the murderer. */
object MurderMystery : Module(
    name = "(A) Murder Mystery",
    category = Categories.MISC,
    description = "Marks who the murderer and detective are."
) {
    private val match by StringSetting("Scoreboard Match", "MURDER\\s*MYSTERY", 128, desc = "Pattern in the sidebar title that means you're in Murder Mystery.", placeholder = "")
    private val inRound by StringSetting("In-Round Match", "(?:Time\\s*Left|Innocents\\s*Left|Role)\\s*:", 128, desc = "Pattern in the sidebar that means a round has started.", placeholder = "")
    private val remember by BooleanSetting("Remember Roles", true, desc = "Remembers each player's role for the rest of the round once it's revealed.")
    private val extraKnives by StringSetting("Extra Knives", "", 256, desc = "Item ids to treat as a knife on top of the built-in list, comma separated.", placeholder = "")
    private val detectiveColor by ColorSetting("Detective", Color(0xFF3C8AFF.toInt()), true, desc = "The colour the detective is marked in.")
    private val murdererColor by ColorSetting("Murderer", Color(0xFFFF3C3C.toInt()), true, desc = "The colour the murderer is marked in.")

    private enum class Role { DETECTIVE, MURDERER }

    private val KNIFE_ITEMS = setOf(
        "wooden_sword", "stone_sword", "iron_sword", "golden_sword", "diamond_sword", "netherite_sword", "wooden_shovel", "stone_shovel",
        "iron_shovel", "golden_shovel", "diamond_shovel", "wooden_axe", "stone_axe", "iron_axe", "golden_axe", "diamond_axe", "wooden_pickaxe",
        "iron_pickaxe", "golden_pickaxe", "wooden_hoe", "iron_hoe", "golden_hoe", "diamond_hoe", "stick", "blaze_rod", "bone", "feather", "shears",
        "name_tag", "carrot_on_a_stick", "carrot", "golden_carrot", "apple", "golden_apple", "enchanted_golden_apple", "cookie", "pumpkin_pie",
        "cooked_beef", "cooked_chicken", "cooked_porkchop", "bread", "salmon", "cooked_salmon", "cod", "cooked_cod", "glistering_melon_slice",
        "quartz", "prismarine_shard", "nether_brick", "brick", "flint", "book", "oak_boat", "sponge", "dead_bush", "rose_bush", "cactus",
        "dragon_egg", "redstone_torch"
    )
    private val KNIFE_NAMES = setOf(
        "default iron sword", "cheapo sword", "shovel", "stick", "wooden axe", "stake", "chewed up bush", "fragile plant", "stick with a hat",
        "blaze rod", "only the best", "jagged knife", "pumpkin pie", "gold digger", "unfortunately colored jacket", "mouse trap",
        "campfire leftovers", "somewhat sharp rock", "big bone", "rudolph's favorite snack", "sparkly snack", "sweet treat", "timber", "prickly",
        "ice shard", "grilled steak", "bloody brick", "basted turkey", "frisbee", "farming implement", "10,000 spoons", "vip golden sword",
        "mvp diamond sword", "the scythe", "shears", "salmon", "rudolph's nose", "freshly frozen baguette", "easter basket", "glistering melon",
        "grimoire", "earthen dagger", "shred", "double death scythe", "gold spray painted shovel"
    )

    private val latched = HashMap<UUID, Role>()
    private var byId = mapOf<Int, Role>()

    init {
        on<TickEvent.End> {
            val self = mc.player
            if (self == null || !inMurderMystery()) return@on clear()
            byId = level.players().filter { it !== self }
                .mapNotNull { player -> resolve(player.uuid, held(player.mainHandItem))?.let { player.id to it } }.toMap()
        }

        on<RenderExtractEvent> {
            val level = mc.level ?: return@on
            for ((id, role) in byId) {
                val player = level.getEntity(id) ?: continue
                val colour = if (role == Role.MURDERER) murdererColor else detectiveColor
                drawStyledBox(player.boundingBox, colour, BoxStyle.OUTLINE, false)
                drawText(role.name.lowercase().replaceFirstChar { it.uppercase() }, player.position().add(0.0, player.bbHeight + 0.6, 0.0), 1f, false)
            }
        }

        on<WorldChangeEvent> { clear() }
    }

    /** The role a player has been given away as, with its colour. */
    fun mark(player: Player): Pair<String, Color>? = when (byId[player.id]) {
        Role.DETECTIVE -> "Detective" to detectiveColor
        Role.MURDERER -> "Murderer" to murdererColor
        null -> null
    }

    private fun clear() {
        latched.clear()
        byId = mapOf()
    }

    private fun held(stack: ItemStack): Role? = when {
        stack.isEmpty -> null
        stack.item == Items.BOW || stack.item == Items.CROSSBOW -> Role.DETECTIVE
        isKnife(stack) -> Role.MURDERER
        else -> null
    }

    private fun isKnife(stack: ItemStack): Boolean {
        val path = BuiltInRegistries.ITEM.getKey(stack.item).path
        if (path in KNIFE_ITEMS || path in extraKnives.split(",").map { it.trim().lowercase() }) return true
        val name = stack.hoverName.string.noControlCodes.trim().lowercase()
        return name in KNIFE_NAMES || "knife" in name
    }

    /** Once the murderer is seen they stay the murderer; a detective's bow can pass to someone else. */
    private fun resolve(who: UUID, seen: Role?): Role? {
        if (!remember) return seen
        val known = latched[who]
        val role = if (known == Role.MURDERER || seen == Role.MURDERER) Role.MURDERER else seen ?: known
        if (role != null) latched[who] = role
        return role
    }

    private fun inMurderMystery(): Boolean {
        val sidebar = ScoreboardUtils.plainSidebar()
        return matches(match, sidebar) && matches(inRound, sidebar)
    }

    private fun matches(pattern: String, text: String) =
        runCatching { Regex(pattern, RegexOption.IGNORE_CASE).containsMatchIn(text) }.getOrDefault(false)

    override fun onDisable() {
        super.onDisable()
        clear()
    }
}
