package com.ashyaddon.utils

import com.odtheking.odin.clickgui.settings.impl.KeybindSetting.Companion.isDown
import com.odtheking.odin.OdinMod.mc
import com.odtheking.odin.utils.itemId
import net.minecraft.client.KeyMapping
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.player.LocalPlayer
import net.minecraft.core.component.DataComponents
import net.minecraft.world.Container
import net.minecraft.world.inventory.AbstractContainerMenu
import net.minecraft.world.inventory.ContainerInput
import net.minecraft.world.item.ItemStack
import kotlin.random.Random

/** Container clicks with a shared pacing gate, so two macros never click in the same window. */
object InvActions {
    private var nextAt = 0L
    private var titled = -1
    private var seen: Screen? = null
    private var title = ""

    // Hypixel menus that open as chests but must never be looted or sorted.
    private val MENU_WORDS = listOf(
        "auction", "bazaar", "shop", "trades", "menu", "storage", "wardrobe", "pets", "bank", "settings",
        "profile", "recipe", "collection", "skyblock", "craft", "anvil", "enchant", "reforge", "salvage", "sack"
    )

    /** Also waits a moment after a new screen opens, so nothing is clicked the tick a menu appears. */
    fun ready(openDelayMs: Int = 250, randomMs: Int = 220): Boolean {
        val screen = mc.gui.screen()
        if (screen != null && screen !== seen) {
            seen = screen
            mark(openDelayMs, randomMs)
        }
        return System.currentTimeMillis() >= nextAt
    }

    /** Next click no sooner than [delayMs], plus up to [randomMs] of jitter. */
    fun mark(delayMs: Int, randomMs: Int) {
        nextAt = System.currentTimeMillis() + delayMs + if (randomMs > 0) Random.nextInt(randomMs + 1) else 0
    }

    fun click(containerId: Int, slot: Int, button: Int, input: ContainerInput) {
        val player = mc.player ?: return
        mc.gameMode?.handleContainerInput(containerId, slot, button, input, player)
    }

    fun clickRaw(containerId: Int, slot: Int, input: ContainerInput) = click(containerId, slot, 0, input)

    fun onContainer(containerId: Int, name: String) {
        titled = containerId
        title = name
    }

    fun isExcluded(containerId: Int): Boolean {
        if (containerId != titled) return false
        val lower = title.lowercase()
        return MENU_WORDS.any { it in lower }
    }

    fun isLootContainer(name: String): Boolean {
        val lower = name.lowercase()
        return lower == "chest" || lower == "large chest" || "loot" in lower
    }

    /** Whether the first [limit] slots of [target] in [menu] have room for [stack]. */
    fun canAccept(menu: AbstractContainerMenu, target: Container, limit: Int, stack: ItemStack): Boolean {
        var seen = 0
        for (slot in menu.slots) {
            if (slot.container !== target) continue
            if (seen++ >= limit) break
            val held = slot.item
            if (held.isEmpty) return true
            if (ItemStack.isSameItemSameComponents(held, stack) && held.count < held.maxStackSize) return true
        }
        return false
    }
}

object Hotbar {
    /** Every slot change goes through here, so [ClickGuard] keeps clicks out of the same tick. */
    fun select(slot: Int) {
        val inventory = mc.player?.inventory ?: return
        if (inventory.selectedSlot == slot) return
        inventory.selectedSlot = slot
        ClickGuard.slotChanged()
    }

    fun slotOfId(self: LocalPlayer, id: String): Int? =
        (0..8).firstOrNull { self.inventory.getItem(it).itemId == id }

    fun slotOf(self: LocalPlayer, name: String): Int? =
        (0..8).firstOrNull { name in self.inventory.getItem(it).hoverName.string }

    fun slotOf(name: String): Int? = mc.player?.let { slotOf(it, name) }
}

object KeyState {
    /** Whether the bound key is held on the keyboard or mouse, ignoring what macros set. */
    fun physicallyDown(minecraft: Minecraft, key: KeyMapping): Boolean = key.key.isDown()

    /** Puts a key the macro pressed back to what the player is holding (or [fallback] for toggle keys). */
    fun restore(minecraft: Minecraft, key: KeyMapping, fallback: Boolean) {
        key.isDown = physicallyDown(minecraft, key) || fallback
    }
}

/** Ravengard heals all say so in their lore. */
object HealItems {
    private val NUMBER = Regex("(\\d+)")

    fun isHeal(stack: ItemStack): Boolean =
        stack.get(DataComponents.LORE)?.lines()?.any { "heal" in it.string.lowercase() } == true

    /** The first number on the heal line, for comparing two heals. */
    fun healPower(stack: ItemStack): Int {
        val line = stack.get(DataComponents.LORE)?.lines()?.firstOrNull { "heal" in it.string.lowercase() } ?: return 0
        return NUMBER.find(line.string)?.value?.toIntOrNull() ?: 0
    }
}
