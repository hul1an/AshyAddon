package com.ashyaddon.features.ravenguard

import com.ashyaddon.Categories
import com.ashyaddon.utils.HealItems
import com.ashyaddon.utils.InvActions
import com.ashyaddon.utils.ItemTags
import com.ashyaddon.utils.Places
import com.ashyaddon.utils.ashyMessage
import com.odtheking.odin.clickgui.settings.RenderableSetting.Companion.withDependency
import com.odtheking.odin.clickgui.settings.impl.BooleanSetting
import com.odtheking.odin.clickgui.settings.impl.NumberSetting
import com.odtheking.odin.events.TickEvent
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Module
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.world.Container
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.inventory.AbstractContainerMenu
import net.minecraft.world.inventory.ContainerInput
import net.minecraft.world.inventory.Slot
import net.minecraft.world.item.ItemStack

/** Ravengard loot: heals first, then the highest crown value, swapping out your cheapest item when full. */
object ChestStealer : Module(
    name = "(A) Chest Stealer",
    category = Categories.RAVENGUARD,
    description = "Empties an open Ravengard chest into your inventory."
) {
    private val minValue by NumberSetting("Min Crowns", 0, 0..100, 1, desc = "Ignores anything worth less than this.")
    private val myClassOnly by BooleanSetting("My Class Only", false, desc = "Only takes items your own class can use.")
    private val delay by NumberSetting("Delay", 150, 60..600, 10, desc = "How long to wait between taking one item and the next.", unit = "ms")
    private val alwaysHeals by BooleanSetting("Always Take Heals", true, desc = "Takes healing items whatever they are worth.")
    private val upgrade by BooleanSetting("Upgrade When Full", true, desc = "With a full bag, swaps out your worst item when something better shows up.")
    private val weaponSlot by NumberSetting("Main Weapon Slot", 1, 1..9, 1, desc = "The hotbar slot your weapon is in, so it never gets treated as junk.")
    private val twoWeapons by BooleanSetting("Two Weapons", false, desc = "Turn on if you carry a second weapon, in the slot below.")
    private val weaponSlot2 by NumberSetting("2nd Weapon Slot", 2, 1..9, 1, desc = "Which hotbar slot that second weapon lives in.").withDependency { twoWeapons }
    private val strongholdValue by NumberSetting("Stronghold Key Value", 100, 0..500, 10, desc = "What a stronghold key is worth to you, for deciding whether to take one.")
    private val autoClose by BooleanSetting("Auto Close", true, desc = "Closes the chest once it has finished emptying it.")
    private val testMode by BooleanSetting("Test Mode", false, desc = "Says in chat what it would take next, without taking, moving or closing anything.")

    private const val MAX_HEALS = 3
    private const val CLOSE_AFTER_IDLE_TICKS = 2
    // Ravengard's equipment slots in the player inventory
    private val EQUIP = 9..12
    private const val MAIN_INV_SLOTS = 36

    private var lastContainerId = Int.MIN_VALUE
    private val reported = HashSet<Int>()
    private var acted = false
    private var eligible = false
    private var idleTicks = 0

    init {
        on<TickEvent.End> {
            val screen = mc.gui.screen() as? AbstractContainerScreen<*>
            if (screen == null) {
                idleTicks = 0
                return@on
            }
            acted = false
            eligible = false
            steal(screen)
            if (autoClose && !testMode && eligible && !acted) {
                if (++idleTicks >= CLOSE_AFTER_IDLE_TICKS) {
                    idleTicks = 0
                    mc.player?.closeContainer()
                }
            } else idleTicks = 0
        }
    }

    private fun steal(screen: AbstractContainerScreen<*>) {
        val player = mc.player ?: return
        val menu = screen.menu
        val title = screen.title.string
        InvActions.onContainer(menu.containerId, title)
        if (!testMode && (!InvActions.isLootContainer(title) || InvActions.isExcluded(menu.containerId) || Places.inTown())) return
        if (menu.containerId != lastContainerId) {
            lastContainerId = menu.containerId
            reported.clear()
            InvActions.mark(250, 220)
            return
        }
        if (!menu.carried.isEmpty || !InvActions.ready()) return
        val inventory = player.inventory
        val chest = largestContainer(menu, inventory) ?: return
        eligible = true
        val myClass = if (myClassOnly) ItemTags.playerClass() else null

        if (alwaysHeals) {
            val bestChestHeal = menu.slots.filter { it.container === chest && it.hasItem() && HealItems.isHeal(it.item) }.maxByOrNull { HealItems.healPower(it.item) }
            if (bestChestHeal != null) {
                if (healsHeld(inventory) < MAX_HEALS) {
                    if (InvActions.canAccept(menu, inventory, MAIN_INV_SLOTS, bestChestHeal.item)) return click(menu, bestChestHeal)
                    if (upgrade) {
                        val cheapest = cheapestSwappable(menu, inventory)
                        if (cheapest != null && InvActions.canAccept(menu, chest, Int.MAX_VALUE, cheapest.item)) return click(menu, cheapest)
                    }
                } else if (upgrade) {
                    val weakest = menu.slots.filter { isMainInvSlot(it, inventory) && HealItems.isHeal(it.item) }.minByOrNull { HealItems.healPower(it.item) }
                    if (weakest != null && HealItems.healPower(bestChestHeal.item) > HealItems.healPower(weakest.item) &&
                        InvActions.canAccept(menu, chest, Int.MAX_VALUE, weakest.item)) return click(menu, weakest)
                }
            }
        }

        val bestChest = menu.slots
            .filter { it.container === chest && it.hasItem() && !HealItems.isHeal(it.item) && (!myClassOnly || forMe(it.item, myClass)) }
            .mapNotNull { slot -> value(slot.item)?.takeIf { it >= minValue }?.let { slot to it } }
            .maxByOrNull { it.second } ?: return
        if (InvActions.canAccept(menu, inventory, MAIN_INV_SLOTS, bestChest.first.item)) return click(menu, bestChest.first)
        if (!upgrade) return
        val cheapest = cheapestSwappable(menu, inventory) ?: return
        if (bestChest.second > (value(cheapest.item) ?: Int.MAX_VALUE) && InvActions.canAccept(menu, chest, Int.MAX_VALUE, cheapest.item)) click(menu, cheapest)
    }

    private fun cheapestSwappable(menu: AbstractContainerMenu, inventory: Container): Slot? =
        menu.slots.filter { canEject(it, inventory) }.mapNotNull { slot -> value(slot.item)?.let { slot to it } }.minByOrNull { it.second }?.first

    private fun canEject(slot: Slot, inventory: Container): Boolean {
        if (!isMainInvSlot(slot, inventory)) return false
        val index = slot.containerSlot
        if (index in EQUIP || index == weaponSlot - 1 || (twoWeapons && index == weaponSlot2 - 1)) return false
        return !HealItems.isHeal(slot.item)
    }

    private fun isMainInvSlot(slot: Slot, inventory: Container) = slot.container === inventory && slot.containerSlot < MAIN_INV_SLOTS && slot.hasItem()

    private fun value(stack: ItemStack): Int? =
        if ("stronghold key" in stack.hoverName.string.lowercase()) strongholdValue else CrownValue.crownValue(stack)

    private fun forMe(stack: ItemStack, myClass: String?) = !ItemTags.greyed(stack) && (myClass == null || ItemTags.usableBy(stack, myClass))

    private fun click(menu: AbstractContainerMenu, slot: Slot) {
        if (testMode) {
            if (reported.add(slot.index)) ashyMessage("Chest Stealer would ${if (slot.container is Inventory) "put back" else "take"} ${slot.item.hoverName.string}.")
            return
        }
        acted = true
        InvActions.click(menu.containerId, slot.index, 0, ContainerInput.QUICK_MOVE)
        InvActions.mark(delay, 80)
    }

    private fun healsHeld(inventory: Container) =
        (0 until inventory.containerSize).map { inventory.getItem(it) }.filter { HealItems.isHeal(it) }.sumOf { it.count }

    private fun largestContainer(menu: AbstractContainerMenu, inventory: Container): Container? =
        menu.slots.filter { it.container !== inventory }.groupingBy { it.container }.eachCount().maxByOrNull { it.value }?.key

    override fun onDisable() {
        super.onDisable()
        lastContainerId = Int.MIN_VALUE
        idleTicks = 0
    }
}
