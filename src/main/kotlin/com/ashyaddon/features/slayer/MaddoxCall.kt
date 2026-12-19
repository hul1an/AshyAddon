package com.ashyaddon.features.slayer

import com.ashyaddon.utils.AbilityPress
import com.ashyaddon.utils.Hotbar
import com.ashyaddon.utils.InvActions
import com.odtheking.odin.OdinMod.mc
import com.odtheking.odin.utils.loreString
import com.odtheking.odin.utils.noControlCodes
import com.odtheking.odin.utils.sendCommand
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.client.player.LocalPlayer
import net.minecraft.network.chat.ClickEvent
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.Style
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.inventory.ContainerInput
import net.minecraft.world.inventory.Slot
import java.util.Optional

/** Rings Maddox on the Badphone and clicks through his menu to a vampire quest. */
internal class MaddoxCall(private val tier: () -> String) {
    private val press = AbilityPress()
    // furthest along first, so a menu showing two of these moves forward
    private val steps = listOf<(Slot) -> Boolean>(
        { name(it) == "Confirm" },
        { slot -> slot.item.loreString.any { CLAIM.containsMatchIn(it.noControlCodes) } },
        { name(it).endsWith("Bloodfiend ${tier()}") },
        { name(it).endsWith("Bloodfiend") }
    )
    private var callAt = 0L
    private var giveUpAt = 0L
    private var returnTo = -1
    private var menuId = -1
    private var menuAt = 0L
    private var clicks = 0

    fun start(delayMs: Long) {
        val now = System.currentTimeMillis()
        press.reset()
        callAt = now + delayMs
        giveUpAt = callAt + GIVE_UP_MS
        returnTo = -1
        menuId = -1
        clicks = 0
    }

    /** Why the call can't go on, or null while it still can. */
    fun tick(self: LocalPlayer): String? {
        press.beginTick()
        val now = System.currentTimeMillis()
        if (now > giveUpAt || clicks > MAX_CLICKS) return "Maddox didn't start a new quest"
        val screen = mc.gui.screen()
        if (screen is AbstractContainerScreen<*>) return menu(screen, now)
        if (screen != null) return null
        if (menuId >= 0) {
            menuId = -1
            callAt = now + REOPEN_MS
        }
        if (now < callAt) return null
        val slot = Hotbar.slotOfId(self, PHONE) ?: return "there's no Maddox Badphone in your hotbar"
        val inventory = self.inventory
        if (inventory.selectedSlot != slot) {
            if (returnTo < 0) returnTo = inventory.selectedSlot
            inventory.selectedSlot = slot
        } else press.click()
        return null
    }

    fun sawPacket(packet: Any) {
        val before = press.landed
        press.sawPacket(packet)
        if (press.landed != before) callAt = System.currentTimeMillis() + RING_MS
    }

    /** The phone can answer with a menu link in chat instead of opening it. */
    fun onChat(component: Component) {
        // only the phone's own lines start like this; a player's message starts with their name
        if (!component.string.noControlCodes.trim().startsWith("✆")) return
        val link = component.visit({ style, text -> Optional.ofNullable(style.clickEvent as? ClickEvent.RunCommand).filter { "OPEN MENU" in text } }, Style.EMPTY)
        link.ifPresent { sendCommand(it.command().removePrefix("/")) }
    }

    fun finish() {
        press.reset()
        val self = mc.player ?: return
        if (menuId >= 0 && mc.gui.screen() is AbstractContainerScreen<*>) self.closeContainer()
        if (returnTo >= 0) self.inventory.selectedSlot = returnTo
        returnTo = -1
        menuId = -1
    }

    private fun menu(screen: AbstractContainerScreen<*>, now: Long): String? {
        val menu = screen.menu
        if (menu.containerId != menuId) {
            menuId = menu.containerId
            menuAt = now
            InvActions.mark(350, 250)
        }
        if (!InvActions.ready()) return null
        val slots = menu.slots.filter { it.container !is Inventory && !it.item.isEmpty }
        val next = steps.firstNotNullOfOrNull { step -> slots.firstOrNull(step) }
        if (next == null) {
            if (now - menuAt < MENU_MS) return null
            return "I don't know this menu: " + slots.map { name(it) }.filter { it.isNotBlank() }.distinct().joinToString()
        }
        clicks++
        menuAt = now
        InvActions.click(menu.containerId, next.index, 0, ContainerInput.PICKUP)
        InvActions.mark(700, 300)
        return null
    }

    private companion object {
        const val PHONE = "AATROX_BADPHONE"
        const val GIVE_UP_MS = 60_000L
        const val RING_MS = 12_000L
        const val REOPEN_MS = 1500L
        const val MENU_MS = 4000L
        const val MAX_CLICKS = 12
        val CLAIM = Regex("click to (claim|collect|complete)", RegexOption.IGNORE_CASE)

        fun name(slot: Slot) = slot.item.hoverName.string.noControlCodes.trim()
    }
}
