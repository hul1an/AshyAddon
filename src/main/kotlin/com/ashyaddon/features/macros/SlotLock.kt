package com.ashyaddon.features.macros

import com.ashyaddon.utils.InvActions
import com.ashyaddon.Categories
import com.ashyaddon.events.ContainerOverlayEvent
import com.ashyaddon.events.TickStartEvent
import com.ashyaddon.utils.ashyMessage
import com.mojang.blaze3d.platform.InputConstants
import com.odtheking.odin.clickgui.settings.impl.BooleanSetting
import com.odtheking.odin.clickgui.settings.impl.KeybindSetting
import com.odtheking.odin.clickgui.settings.impl.KeybindSetting.Companion.isDown
import com.odtheking.odin.clickgui.settings.impl.StringSetting
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Module
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.world.entity.player.Player
import net.minecraft.world.inventory.ContainerInput
import net.minecraft.world.inventory.Slot

/**
 * Hover a slot in any inventory and tap the lock key to lock it. Hold the key and click two slots to pair them;
 * shift-clicking either one then swaps them. Locked slots can't be clicked, number-key swapped or dropped.
 */
object SlotLock : Module(
    name = "(A) Slot Lock",
    category = Categories.MACROS,
    description = "Slot locking for items in your inventory."
) {
    private val lockKey by KeybindSetting("Lock Key", InputConstants.UNKNOWN, desc = "Locks or unlocks the slot under your mouse in an inventory.")
    private val showOverlay by BooleanSetting("Show Overlay", true, desc = "Draws a marker on locked slots.")
    private var locked by StringSetting("Locked Slots", "", 256, desc = "Which slots are locked. Set these with the lock key.", placeholder = "")
    private var pairs by StringSetting("Swap Pairs", "", 256, desc = "Pairs of slots that swap together, written as a:b.", placeholder = "")

    private const val INVENTORY_SLOTS = 36
    private const val HOTBAR = 9
    private const val LOCK_FILL = 0x60FFC83C
    private const val LOCK_EDGE = 0xFFFFC83C.toInt()
    private const val PAIR_FILL = 0x603C8CFF
    private const val PAIR_EDGE = 0xFF3C8CFF.toInt()

    private var keyHeld = false
    private var armed = -1
    private var pairing = -1
    private var paired = false
    private val owedClicks = ArrayDeque<Int>()
    private var owedMenu = -1

    init {
        on<TickStartEvent> {
            if (owedClicks.isEmpty()) return@on
            val menu = (mc.gui.screen() as? AbstractContainerScreen<*>)?.menu
            if (menu == null || menu.containerId != owedMenu) return@on owedClicks.clear()
            if (!InvActions.ready(0, 0)) return@on
            InvActions.click(owedMenu, owedClicks.removeFirst(), 0, ContainerInput.PICKUP)
            InvActions.mark(70, 60)
        }
        on<TickStartEvent> {
            val player = mc.player
            val screen = mc.gui.screen() as? AbstractContainerScreen<*>
            if (screen == null || player == null || lockKey == InputConstants.UNKNOWN) return@on releaseKey(false)
            val down = lockKey.isDown()
            if (down == keyHeld) return@on
            if (!down) return@on releaseKey(true)
            keyHeld = true
            paired = false
            pairing = -1
            armed = inventorySlotOf(player, screen.hoveredSlot)
        }
        // the drop key on a locked hotbar slot, outside any screen
        on<TickStartEvent> {
            val player = mc.player ?: return@on
            if (mc.gui.screen() != null || !isLocked(player.inventory.selectedSlot)) return@on
            while (mc.options.keyDrop.consumeClick()) Unit
        }
        on<ContainerOverlayEvent> {
            val player = mc.player ?: return@on
            if (!showOverlay) return@on
            for (slot in screen.menu.slots) {
                val index = inventorySlotOf(player, slot)
                if (index < 0 || !isLocked(index)) continue
                val isPaired = partnerOf(index) >= 0
                val x = screen.leftPos + slot.x
                val y = screen.topPos + slot.y
                graphics.fill(x, y, x + 16, y + 16, if (isPaired) PAIR_FILL else LOCK_FILL)
                graphics.outline(x, y, 16, 16, if (isPaired) PAIR_EDGE else LOCK_EDGE)
            }
        }
    }

    /** Called before a container click goes through; true cancels it. */
    @JvmStatic
    fun onSlotClick(screen: AbstractContainerScreen<*>, slot: Slot?, button: Int, input: ContainerInput): Boolean {
        val player = mc.player ?: return false
        if (!enabled) return false
        if (owedClicks.isNotEmpty()) return true
        val index = inventorySlotOf(player, slot)
        if (keyHeld && index >= 0) return pairClick(index)
        if (input == ContainerInput.QUICK_MOVE && index >= 0 && partnerOf(index) >= 0) {
            swapPair(screen, player, index, partnerOf(index))
            return true
        }
        if (input == ContainerInput.SWAP && button in 0 until HOTBAR && isLocked(button)) return true
        return index >= 0 && isLocked(index)
    }

    private fun isLocked(index: Int) = enabled && index in slots()

    private fun slots(): Set<Int> = locked.split(',').mapNotNull { it.trim().toIntOrNull() }.toSet()

    private fun pairMap(): Map<Int, Int> {
        val map = LinkedHashMap<Int, Int>()
        for (part in pairs.split(',')) {
            val halves = part.trim().split(':')
            val a = halves.getOrNull(0)?.trim()?.toIntOrNull() ?: continue
            val b = halves.getOrNull(1)?.trim()?.toIntOrNull() ?: continue
            map[a] = b
            map[b] = a
        }
        return map
    }

    private fun partnerOf(index: Int) = pairMap()[index] ?: -1

    private fun writePairs(map: Map<Int, Int>) {
        val written = HashSet<Int>()
        pairs = map.entries.filter { written.add(it.key) && written.add(it.value) }.joinToString(",") { "${it.key}:${it.value}" }
    }

    private fun releaseKey(toggle: Boolean) {
        if (toggle && !paired && armed >= 0) {
            val set = slots().toMutableSet()
            if (set.remove(armed)) {
                val partner = partnerOf(armed)
                if (partner >= 0) writePairs(pairMap() - armed - partner)
            } else set.add(armed)
            locked = set.sorted().joinToString(",")
        }
        keyHeld = false
        paired = false
        pairing = -1
        armed = -1
    }

    private fun pairClick(index: Int): Boolean {
        paired = true
        when {
            pairing < 0 -> {
                pairing = index
                ashyMessage("Swap pair: slot $index. Now click the slot to pair it with.")
            }
            pairing == index -> {
                pairing = -1
                ashyMessage("Swap pair cancelled.")
            }
            else -> {
                val map = pairMap().toMutableMap()
                map.remove(map[pairing])
                map.remove(map[index])
                map[pairing] = index
                map[index] = pairing
                writePairs(map)
                locked = (slots() + pairing + index).sorted().joinToString(",")
                ashyMessage("Swap pair: slots $pairing and $index. Shift-click either one to swap them.")
                pairing = -1
            }
        }
        return true
    }

    private fun swapPair(screen: AbstractContainerScreen<*>, player: Player, a: Int, b: Int) {
        val menu = screen.menu
        val slotA = menu.slots.firstOrNull { inventorySlotOf(player, it) == a } ?: return
        val slotB = menu.slots.firstOrNull { inventorySlotOf(player, it) == b } ?: return
        val gameMode = mc.gameMode ?: return
        when {
            b < HOTBAR -> gameMode.handleContainerInput(menu.containerId, slotA.index, b, ContainerInput.SWAP, player)
            a < HOTBAR -> gameMode.handleContainerInput(menu.containerId, slotB.index, a, ContainerInput.SWAP, player)
            else -> {
                owedMenu = menu.containerId
                owedClicks.addAll(listOf(slotA.index, slotB.index, slotA.index))
            }
        }
    }

    private fun inventorySlotOf(player: Player, slot: Slot?): Int {
        if (slot == null || slot.container !== player.inventory) return -1
        return slot.containerSlot.takeIf { it in 0 until INVENTORY_SLOTS } ?: -1
    }
}
