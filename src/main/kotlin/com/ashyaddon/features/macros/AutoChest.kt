package com.ashyaddon.features.macros

import com.ashyaddon.Categories
import com.ashyaddon.utils.InvActions
import com.odtheking.odin.clickgui.settings.RenderableSetting.Companion.withDependency
import com.odtheking.odin.clickgui.settings.impl.BooleanSetting
import com.odtheking.odin.clickgui.settings.impl.NumberSetting
import com.odtheking.odin.clickgui.settings.impl.SelectorSetting
import com.odtheking.odin.clickgui.settings.impl.StringSetting
import com.odtheking.odin.events.GuiEvent
import com.odtheking.odin.events.TickEvent
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Module
import net.minecraft.client.gui.screens.inventory.ContainerScreen
import net.minecraft.core.component.DataComponents
import net.minecraft.world.Container
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.ai.attributes.Attributes
import net.minecraft.world.inventory.ChestMenu
import net.minecraft.world.inventory.ContainerInput
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.component.ItemAttributeModifiers
import net.minecraft.world.level.block.IronBarsBlock

/** For chest loot on servers like Sky Wars; SkyBlock menus are kept out by InvActions' exclusions and the button check. */
object AutoChest : Module(
    name = "(A) Auto Chest",
    category = Categories.MACROS,
    description = "Takes the loot out of a chest you open."
) {
    private enum class GuiCheck { NONE, SMART, STRICT }

    private val delay by NumberSetting("Delay", 150, 50..600, 10, desc = "How long to wait between taking one item and the next.", unit = "ms")
    private val autoClose by BooleanSetting("Auto Close", true, desc = "Closes the chest once there is nothing left to take.")
    private val onlyUpgrades by BooleanSetting("Only Upgrades", true, desc = "Leaves weapons and armour behind unless they beat what you already carry.")
    private val blacklist by StringSetting("Never Take", "", 256, desc = "Comma separated names it always leaves in the chest.", placeholder = "")
    private val guiCheck by SelectorSetting("Gui Check", GuiCheck.SMART, desc = "Smart leaves windows that are mostly buttons alone. Strict also wants a name it knows.")
    private val titles by StringSetting("Titles", "chest,cofre,coffre,truhe,kiste", 256, desc = "Comma separated window names that count as a chest.", placeholder = "").withDependency { guiCheck == GuiCheck.STRICT }
    private val skipMenuItems by BooleanSetting("Skip Buttons", true, desc = "Never takes an item that reads like a button rather than loot.")
    private val menuWords by StringSetting(
        "Button Words",
        "click,right click,shop,lobby,hub,teleport,exit,play,back,close,next page,previous page,selector,profile,settings,cosmetics,gadget,emote,friends,recipe book",
        512, desc = "Words that give a button away. An item named with one of these is treated as a button.",
        placeholder = ""
    ).withDependency { skipMenuItems }

    private const val MAIN_INV_SLOTS = 36
    private const val CLOSE_AFTER_IDLE_TICKS = 2
    private const val FLASH_MS = 300L

    private var idleTicks = 0
    private val flashes = HashMap<Int, Long>()
    private val heldScores = HashMap<EquipmentSlot, Double>()

    init {
        on<TickEvent.End> {
            val now = System.currentTimeMillis()
            flashes.values.removeIf { now - it >= FLASH_MS }
            val player = mc.player
            val screen = mc.gui.screen() as? ContainerScreen
            if (player == null || screen == null) {
                idleTicks = 0
                flashes.clear()
                return@on
            }
            val menu = screen.menu
            InvActions.onContainer(menu.containerId, screen.title.string)
            if (InvActions.isExcluded(menu.containerId) || !isRealChest(screen, menu) || !menu.carried.isEmpty) {
                idleTicks = 0
                return@on
            }
            val chest = menu.container
            val inventory = player.inventory
            heldScores.clear()
            val target = menu.slots.firstOrNull { it.container === chest && it.hasItem() && worthTaking(it.item, inventory) && InvActions.canAccept(menu, inventory, MAIN_INV_SLOTS, it.item) }
            when {
                target != null -> {
                    idleTicks = 0
                    if (!InvActions.ready()) return@on
                    InvActions.click(menu.containerId, target.index, 0, ContainerInput.QUICK_MOVE)
                    InvActions.mark(delay, 80)
                    flashes[target.index] = now
                }
                !autoClose -> idleTicks = 0
                ++idleTicks >= CLOSE_AFTER_IDLE_TICKS -> {
                    idleTicks = 0
                    player.closeContainer()
                }
            }
        }

        on<GuiEvent.RenderSlot> {
            val clickedAt = flashes[slot.index] ?: return@on
            val age = (System.currentTimeMillis() - clickedAt) / FLASH_MS.toFloat()
            if (age >= 1f) return@on
            val alpha = (255f * (1f - age) * (1f - age)).toInt()
            guiGraphics.fill(slot.x, slot.y, slot.x + 16, slot.y + 16, (alpha shl 24) or 0xCCCCCC)
        }
    }

    private fun worthTaking(stack: ItemStack, inventory: Container): Boolean {
        val name = stack.hoverName.string
        if (matches(name, blacklist)) return false
        if (skipMenuItems && isMenuItem(stack, name)) return false
        if (!onlyUpgrades) return true
        val kind = gearKind(stack) ?: return true
        return gearScore(stack, kind) > heldScores.getOrPut(kind) { bestHeld(inventory, kind) }
    }

    private fun isRealChest(screen: ContainerScreen, menu: ChestMenu): Boolean = when (guiCheck) {
        GuiCheck.NONE -> true
        GuiCheck.STRICT -> matches(screen.title.string, titles) && !looksLikeMenu(menu)
        GuiCheck.SMART -> !looksLikeMenu(menu)
    }

    private fun looksLikeMenu(menu: ChestMenu): Boolean {
        val filled = menu.slots.filter { it.container === menu.container && it.hasItem() }
        val buttons = filled.count { isMenuItem(it.item, it.item.hoverName.string) }
        return filled.isNotEmpty() && buttons * 2 >= filled.size
    }

    private fun isMenuItem(stack: ItemStack, name: String): Boolean {
        val item = stack.item
        if (item is BlockItem && item.block is IronBarsBlock) return true
        return matches(name, menuWords)
    }

    private fun gearKind(stack: ItemStack): EquipmentSlot? {
        val equippable = stack.get(DataComponents.EQUIPPABLE)
        if (equippable != null) {
            val slot = equippable.slot()
            return if (slot == EquipmentSlot.HEAD || slot == EquipmentSlot.CHEST || slot == EquipmentSlot.LEGS || slot == EquipmentSlot.FEET) slot else null
        }
        return if (gearScore(stack, EquipmentSlot.MAINHAND) > 0.0) EquipmentSlot.MAINHAND else null
    }

    private fun gearScore(stack: ItemStack, kind: EquipmentSlot): Double {
        val modifiers = stack.getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY)
        if (modifiers.modifiers().isEmpty()) return 0.0
        return if (kind == EquipmentSlot.MAINHAND) modifiers.compute(Attributes.ATTACK_DAMAGE, 0.0, EquipmentSlot.MAINHAND)
        else modifiers.compute(Attributes.ARMOR, 0.0, kind) + modifiers.compute(Attributes.ARMOR_TOUGHNESS, 0.0, kind)
    }

    private fun bestHeld(inventory: Container, kind: EquipmentSlot): Double =
        (0 until inventory.containerSize).map { inventory.getItem(it) }.filter { !it.isEmpty && gearKind(it) == kind }.maxOfOrNull { gearScore(it, kind) } ?: 0.0

    private fun matches(name: String, csv: String): Boolean {
        val lower = name.lowercase()
        return csv.split(",").map { it.trim().lowercase() }.any { it.isNotEmpty() && it in lower }
    }

    override fun onDisable() {
        super.onDisable()
        idleTicks = 0
        flashes.clear()
        heldScores.clear()
    }
}
