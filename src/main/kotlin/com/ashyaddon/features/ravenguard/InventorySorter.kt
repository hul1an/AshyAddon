package com.ashyaddon.features.ravenguard

import com.ashyaddon.Categories
import com.ashyaddon.features.ravenguard.ItemRarity
import com.ashyaddon.utils.InvActions
import com.ashyaddon.utils.ashyMessage
import com.mojang.blaze3d.platform.InputConstants
import com.odtheking.odin.clickgui.settings.impl.BooleanSetting
import com.odtheking.odin.clickgui.settings.impl.KeybindSetting
import com.odtheking.odin.clickgui.settings.impl.KeybindSetting.Companion.isDown
import com.odtheking.odin.clickgui.settings.impl.NumberSetting
import com.odtheking.odin.events.TickEvent
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Module
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.world.entity.player.Player
import net.minecraft.world.inventory.AbstractContainerMenu
import net.minecraft.world.inventory.ContainerInput
import net.minecraft.world.inventory.Slot
import net.minecraft.world.item.ItemStack

/** One pickup-swap at a time: pick up the first out-of-place item, drop it where it belongs, put the displaced one back. */
object InventorySorter : Module(
    name = "(A) Inventory Sorter",
    category = Categories.RAVENGUARD,
    description = "Sorts your inventory by Ravengard rarity and value."
) {
    private val sortKey by KeybindSetting("Sort Key", InputConstants.UNKNOWN, desc = "The key that sorts the inventory you have open.")
    private val delay by NumberSetting("Delay", 120, 40..400, 10, desc = "How long to wait between moving one item and the next.", unit = "ms")
    private val includeHotbar by BooleanSetting("Include Hotbar", false, desc = "Sorts your hotbar along with the rest.")

    private val EQUIP = 9..12
    // first slot past the hotbar and equipment
    private const val FIRST_FREE = 13
    private const val CAP = 120

    private var sorting = false
    private var sortingMenu = 0
    private var phase = 0
    private var swapA = 0
    private var swapB = 0
    private var swaps = 0
    private var keyHeld = false

    private val ORDER = Comparator<ItemStack> { a, b ->
        if (a.isEmpty || b.isEmpty) return@Comparator a.isEmpty.compareTo(b.isEmpty)
        compareValuesBy(b, a, { rank(it) }, { value(it) }).takeIf { it != 0 }
            ?: itemId(a).compareTo(itemId(b)).takeIf { it != 0 }
            ?: b.count.compareTo(a.count)
    }

    init {
        on<TickEvent.End> {
            val open = if (mc.player != null) (mc.gui.screen() as? AbstractContainerScreen<*>)?.menu else null
            if (sorting && (open == null || open.containerId != sortingMenu)) {
                sorting = false
                phase = 0
                ashyMessage("Inventory Sorter stopped: the menu closed.")
            }
            if (open == null) {
                keyHeld = false
                return@on
            }
            val down = sortKey.isDown()
            if (down && !keyHeld && !sorting) {
                sorting = true
                sortingMenu = open.containerId
                phase = 0
                swaps = 0
            }
            keyHeld = down
            if (!sorting || !InvActions.ready()) return@on
            when {
                phase == 1 -> {
                    InvActions.click(open.containerId, swapB, 0, ContainerInput.PICKUP)
                    InvActions.mark(delay, 60)
                    phase = if (open.carried.isEmpty) 0 else 2
                }
                phase == 2 -> {
                    InvActions.click(open.containerId, swapA, 0, ContainerInput.PICKUP)
                    InvActions.mark(delay, 60)
                    phase = 0
                }
                open.carried.isEmpty -> step(open, mc.player ?: return@on)
            }
        }
    }

    private fun step(open: AbstractContainerMenu, player: Player) {
        val region = region(open, player)
        if (region.size < 2) return finish("nothing to sort")
        val current = region.map { it.item }
        val desired = current.sortedWith(ORDER)
        val from = current.indices.firstOrNull { !sameKey(current[it], desired[it]) } ?: return finish("sorted")
        val to = (from + 1 until current.size).firstOrNull { sameKey(current[it], desired[from]) }
        if (to == null || ++swaps > CAP) return finish("sorted")
        swapA = region[from].index
        swapB = region[to].index
        InvActions.click(open.containerId, swapA, 0, ContainerInput.PICKUP)
        InvActions.mark(delay, 60)
        phase = 1
    }

    private fun finish(message: String) {
        sorting = false
        phase = 0
        ashyMessage("Inventory Sorter: $message.")
    }

    private fun region(menu: AbstractContainerMenu, player: Player): List<Slot> {
        val inventory = player.inventory
        val lowest = if (includeHotbar) 0 else FIRST_FREE
        return menu.slots.filter { it.container === inventory && it.containerSlot < 36 && it.containerSlot !in EQUIP && it.containerSlot >= lowest }
            .sortedBy { it.containerSlot }
    }

    private fun sameKey(a: ItemStack, b: ItemStack): Boolean =
        if (a.isEmpty || b.isEmpty) a.isEmpty && b.isEmpty
        else rank(a) == rank(b) && value(a) == value(b) && a.count == b.count && itemId(a) == itemId(b)

    private fun rank(stack: ItemStack) = when (ItemRarity.rarityOf(stack)) {
        null -> 0
        "mythic" -> 6
        "legendary" -> 5
        "epic" -> 4
        "rare" -> 3
        "uncommon" -> 2
        else -> 1
    }

    private fun value(stack: ItemStack) = CrownValue.crownValue(stack) ?: 0

    private fun itemId(stack: ItemStack) = BuiltInRegistries.ITEM.getKey(stack.item).toString()

    override fun onDisable() {
        super.onDisable()
        sorting = false
        phase = 0
        keyHeld = false
    }
}
