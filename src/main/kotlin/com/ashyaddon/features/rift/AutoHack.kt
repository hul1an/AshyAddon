package com.ashyaddon.features.rift

import com.ashyaddon.Categories
import com.ashyaddon.events.TickStartEvent
import com.ashyaddon.utils.InvActions
import com.ashyaddon.utils.ItemTags
import com.odtheking.odin.events.MessageEvent
import com.odtheking.odin.events.RenderExtractEvent
import com.odtheking.odin.events.SetSlotEvent
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Module
import com.odtheking.odin.utils.Color
import com.odtheking.odin.utils.noControlCodes
import com.odtheking.odin.utils.render.BoxStyle
import com.odtheking.odin.utils.render.drawStyledBox
import com.odtheking.odin.utils.render.drawText
import com.odtheking.odin.utils.skyblock.Island
import com.odtheking.odin.utils.skyblock.LocationUtils
import net.minecraft.core.component.DataComponents
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.inventory.ChestMenu
import net.minecraft.world.inventory.ContainerInput
import net.minecraft.world.item.ItemStack
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3

object AutoHack : Module(
    name = "(A) Auto Hack",
    category = Categories.RIFT,
    description = "Solves the Rift terminal hacking menu, then sets the terminal to the colour Unhinged Kloon's rainbow needs. With the visor on, boxes each terminal and marks the done ones."
) {
    private class Terminal(val x: Double, val y: Double, val z: Double, val colour: String, val argb: Int)

    private const val HACK_TITLE = "Hacking"
    private const val PICKER_TITLE = "Hacked Terminal Color Picker"
    private const val VISOR_ID = "RETRO_ENCABULATING_VISOR"
    private const val RECLICK_TICKS = 10
    private const val TERMINAL_RANGE = 10.0
    private val COLOUR_SET = Regex("You've set the color of this terminal to (\\w+)!")
    private val DONE = Color(0xFF55FF55.toInt())
    private val TERMINALS = listOf(
        Terminal(-68.5, 65.0, -62.5, "RED", 0xFFFF5555.toInt()),
        Terminal(-43.5, 71.0, -61.5, "ORANGE", 0xFFFFAA00.toInt()),
        Terminal(-38.5, 71.0, -94.5, "YELLOW", 0xFFFFFF55.toInt()),
        Terminal(-61.5, 71.0, -82.5, "GREEN", 0xFF55FF55.toInt()),
        Terminal(-32.5, 70.0, -134.0, "AQUA", 0xFF00AAAA.toInt()),
        Terminal(-66.0, 70.2, -118.5, "BLUE", 0xFF5555FF.toInt()),
        Terminal(-88.5, 73.0, -114.5, "PURPLE", 0xFFAA00AA.toInt()),
        Terminal(-109.5, 73.0, -106.5, "PINK", 0xFFFF55FF.toInt())
    )

    private var tick = 0L
    private var menuId = Int.MIN_VALUE
    private val firstLook = arrayOfNulls<Any>(5)
    private val clickedAt = LongArray(5) { Long.MIN_VALUE / 2 }
    private var lastClick = -1L
    private var pickedFor = Int.MIN_VALUE
    private val done = HashSet<String>()

    init {
        on<TickStartEvent> {
            tick++
            menu(HACK_TITLE)?.let { return@on solve(it) }
            menu(PICKER_TITLE)?.let { pick(it) }
        }
        on<SetSlotEvent> {
            menu(HACK_TITLE)?.takeIf { it === menu }?.let { solve(it) }
        }
        on<MessageEvent.Chat> {
            if (mc.player == null) return@on
            val set = COLOUR_SET.matchEntire(message.noControlCodes.trim()) ?: return@on
            val here = nearest() ?: return@on
            if (set.groupValues[1].uppercase() == here.colour) done.add(here.colour) else done.remove(here.colour)
        }
        on<RenderExtractEvent> {
            val player = mc.player ?: return@on
            if (mc.gui.hud.isHidden || !LocationUtils.isCurrentArea(Island.Rift)) return@on
            if (ItemTags.skyblockId(player.getItemBySlot(EquipmentSlot.HEAD)) != VISOR_ID) return@on
            for (terminal in TERMINALS) {
                val finished = terminal.colour in done
                val box = AABB(terminal.x - 0.5, terminal.y, terminal.z - 0.5, terminal.x + 0.5, terminal.y + 1.0, terminal.z + 0.5)
                drawStyledBox(box, if (finished) DONE else Color(terminal.argb), BoxStyle.OUTLINE, false)
                if (finished) drawText("§a✔ done", Vec3(terminal.x, terminal.y + 1.35, terminal.z), 1f, false)
            }
        }
    }

    override fun onDisable() {
        menuId = Int.MIN_VALUE
        pickedFor = Int.MIN_VALUE
        firstLook.fill(null)
        clickedAt.fill(Long.MIN_VALUE / 2)
        super.onDisable()
    }

    /** Each of the 5 rows scrolls; click the row's aligned slot when it shows the number above it. */
    private fun solve(menu: ChestMenu) {
        if (menu.containerId != menuId) {
            menuId = menu.containerId
            firstLook.fill(null)
            clickedAt.fill(Long.MIN_VALUE / 2)
        }
        if (menu.slots.size < 90 || lastClick == tick || !InvActions.ready(150, 100)) return
        for (row in 0 until 5) {
            val target = menu.getSlot(2 + row).item
            if (target.isEmpty) continue
            val look = look(target)
            if (firstLook[row] == null) firstLook[row] = look
            if (firstLook[row] != look || tick - clickedAt[row] < RECLICK_TICKS) continue
            val slot = (row + 1) * 9 + 2 + row
            val want = number(target)
            if (want >= 0 && want == number(menu.getSlot(slot).item)) {
                InvActions.click(menu.containerId, slot, 0, ContainerInput.PICKUP)
                clickedAt[row] = tick
                lastClick = tick
                return
            }
        }
    }

    private fun pick(menu: ChestMenu) {
        if (menu.containerId == pickedFor || !InvActions.ready()) return
        val colour = nearest()?.colour?.lowercase()
        pickedFor = menu.containerId
        if (colour == null) return
        for (slot in 0 until menu.slots.size - 36) {
            val lore = menu.getSlot(slot).item.get(DataComponents.LORE)?.lines() ?: continue
            if (lore.any { "color: $colour" in it.string.noControlCodes.lowercase() }) {
                InvActions.click(menu.containerId, slot, 0, ContainerInput.PICKUP)
                return
            }
        }
        pickedFor = Int.MIN_VALUE
    }

    private fun number(stack: ItemStack): Int {
        if (stack.isEmpty) return -1
        val digits = stack.hoverName.string.noControlCodes.filter { it.isDigit() }
        return if (digits.isNotEmpty() && digits.length <= 3) digits.toInt() else stack.count
    }

    private fun look(stack: ItemStack): Any =
        listOf(stack.item, stack.get(DataComponents.PROFILE), stack.get(DataComponents.ITEM_MODEL), stack.get(DataComponents.CUSTOM_MODEL_DATA))

    private fun nearest(): Terminal? {
        val self = mc.player ?: return null
        return TERMINALS.filter { self.distanceToSqr(it.x, it.y, it.z) <= TERMINAL_RANGE * TERMINAL_RANGE }
            .minByOrNull { self.distanceToSqr(it.x, it.y, it.z) }
    }

    private fun menu(title: String): ChestMenu? {
        val player = mc.player ?: return null
        val screen = mc.gui.screen() ?: return null
        val menu = player.containerMenu as? ChestMenu ?: return null
        if (mc.gameMode == null || !LocationUtils.isCurrentArea(Island.Rift)) return null
        return if (screen.title.string.noControlCodes.trim() == title) menu else null
    }
}
