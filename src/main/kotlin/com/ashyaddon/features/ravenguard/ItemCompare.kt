package com.ashyaddon.features.ravenguard

import com.ashyaddon.Categories
import com.ashyaddon.events.ContainerOverlayEvent
import com.ashyaddon.utils.ItemTags
import com.odtheking.odin.clickgui.settings.impl.BooleanSetting
import com.odtheking.odin.clickgui.settings.impl.ColorSetting
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Module
import com.odtheking.odin.utils.Color
import com.odtheking.odin.utils.render.roundedRect
import com.odtheking.odin.utils.render.text
import net.minecraft.client.player.LocalPlayer
import net.minecraft.core.component.DataComponents
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.item.ItemStack
import kotlin.math.roundToLong

/** Ravengard gear: reads every "Stat: number" lore line and compares against what you wear or hold. */
object ItemCompare : Module(
    name = "(A) Item Compare",
    category = Categories.RAVENGUARD,
    description = "Hover a Ravengard item to see it against what you've got."
) {
    private val showUnchanged by BooleanSetting("Show Unchanged Stats", true, desc = "Lists the stats that are the same as well as the ones that differ.")
    private val showVerdict by BooleanSetting("Verdict Line", true, desc = "A one-line summary saying whether it is an upgrade.")
    private val compareWeapons by BooleanSetting("Compare Weapons", true, desc = "Also compares weapons.")
    private val betterColor by ColorSetting("Higher", Color(0xFF4AE080.toInt()), true, desc = "The colour for a stat that is better.")
    private val worseColor by ColorSetting("Lower", Color(0xFFF87171.toInt()), true, desc = "The colour for a stat that is worse.")

    private val LABEL_COLON = Regex("^([A-Za-z][A-Za-z '/-]*?)\\s*[:：]\\s*([+-]?\\d[\\d,]*(?:\\.\\d+)?)\\s*(%?)$")
    private val LABEL_SPACE = Regex("^([A-Za-z][A-Za-z '/-]*?)\\s+([+-]?\\d[\\d,]*(?:\\.\\d+)?)\\s*(%?)$")
    private val NUM_FIRST = Regex("^([+-]?\\d[\\d,]*(?:\\.\\d+)?)\\s*(%?)\\s+([A-Za-z][A-Za-z '/-]*)$")
    private const val CROWN = 0x1F451
    // Ravengard's equipment slots in the player inventory
    private val EQUIP = 9..12
    private const val PAD = 6
    private const val ROW_H = 11

    private class Row(val label: String, val values: String, val delta: String, val color: Color)

    init {
        on<ContainerOverlayEvent> {
            val slot = screen.hoveredSlot ?: return@on
            if (!slot.hasItem()) return@on
            val hovered = slot.item
            val hoveredStats = statsOf(hovered)
            if (hoveredStats.isEmpty()) return@on
            val target = targetFor(mc.player ?: return@on, hovered, hoveredStats) ?: return@on
            val targetStats = statsOf(target)
            var up = 0
            var down = 0
            val rows = (hoveredStats.keys + targetStats.keys).mapNotNull { key ->
                val mine = hoveredStats[key] ?: 0.0
                val theirs = targetStats[key] ?: 0.0
                val delta = mine - theirs
                if (delta > 0) up++ else if (delta < 0) down++ else if (!showUnchanged) return@mapNotNull null
                Row(key, "${number(theirs)} → ${number(mine)}", if (delta == 0.0) "" else (if (delta > 0) "+" else "") + number(delta),
                    if (delta > 0) betterColor else if (delta < 0) worseColor else Color(0xFF9A9AA8.toInt()))
            }
            if (rows.isEmpty()) return@on
            val title = "§7vs §d" + target.hoverName.string
            val verdict = if (showVerdict) verdict(up, down) else null
            val font = mc.font
            val labelW = rows.maxOf { font.width(it.label) }
            val valueW = rows.maxOf { font.width(it.values) }
            val deltaW = rows.maxOf { font.width(it.delta) }.let { if (it > 0) it + 8 else 0 }
            val width = maxOf(labelW + 12 + valueW + deltaW, font.width(title), verdict?.let { font.width(it) } ?: 0) + PAD * 2
            val height = PAD * 2 + 14 + rows.size * ROW_H + (if (verdict != null) 14 else 0)
            var x = screen.leftPos - width - PAD
            if (x < PAD) x = screen.leftPos + screen.imageWidth + PAD
            val y = (screen.topPos + slot.y - 8).coerceIn(PAD, maxOf(PAD, screen.height - height - PAD))
            graphics.nextStratum()
            graphics.roundedRect(x, y, x + width, y + height, 0xF0181820.toInt(), 6f)
            graphics.text(title, x + PAD, y + PAD)
            graphics.fill(x + PAD, y + PAD + 11, x + width - PAD, y + PAD + 12, 0x40FFFFFF)
            var rowY = y + PAD + 15
            for (row in rows) {
                graphics.text(row.label, x + PAD, rowY, Color(0xFF9A9AA8.toInt()))
                graphics.text(row.values, x + width - PAD - deltaW - font.width(row.values), rowY)
                if (row.delta.isNotEmpty()) graphics.text(row.delta, x + width - PAD - font.width(row.delta), rowY, row.color)
                rowY += ROW_H
            }
            if (verdict != null) {
                graphics.fill(x + PAD, rowY + 1, x + width - PAD, rowY + 2, 0x40FFFFFF)
                val colour = if (up > 0 && down == 0) betterColor else if (down > 0 && up == 0) worseColor else Color(0xFFC9A0FF.toInt())
                graphics.text(verdict, x + PAD, rowY + 4, colour)
            }
        }
    }

    private fun statsOf(stack: ItemStack): Map<String, Double> {
        val out = LinkedHashMap<String, Double>()
        for (line in stack.get(DataComponents.LORE)?.lines() ?: return out) {
            val (key, value) = parseLine(line.string) ?: continue
            out.merge(key, value, Double::plus)
        }
        return out
    }

    private fun parseLine(raw: String): Pair<String, Double>? {
        if (raw.codePoints().anyMatch { it == CROWN } || "Crowns" in raw) return null
        // private-use glyphs are Ravengard's stat icons
        val s = buildString { raw.codePoints().forEach { if (it !in 0xE000..0xF8FF) appendCodePoint(it) } }.trim()
        if (s.isEmpty()) return null
        LABEL_COLON.matchEntire(s)?.let { return stat(it.groupValues[1], it.groupValues[2], it.groupValues[3]) }
        LABEL_SPACE.matchEntire(s)?.let { return stat(it.groupValues[1], it.groupValues[2], it.groupValues[3]) }
        NUM_FIRST.matchEntire(s)?.let { return stat(it.groupValues[3], it.groupValues[1], it.groupValues[2]) }
        return null
    }

    private fun stat(label: String, number: String, percent: String): Pair<String, Double>? {
        val value = number.replace(",", "").toDoubleOrNull() ?: return null
        return (label.trim() + if (percent.isEmpty()) "" else " %") to value
    }

    private fun equipped(player: LocalPlayer): List<ItemStack> {
        val out = ArrayList<ItemStack>()
        EquipmentSlot.VALUES.forEach { addUnique(out, player.getItemBySlot(it)) }
        EQUIP.forEach { addUnique(out, player.inventory.getItem(it)) }
        return out
    }

    private fun addUnique(list: MutableList<ItemStack>, stack: ItemStack) {
        if (!stack.isEmpty && list.none { it === stack }) list.add(stack)
    }

    private fun targetFor(player: LocalPlayer, hovered: ItemStack, hoveredStats: Map<String, Double>): ItemStack? {
        val equipped = equipped(player)
        if (equipped.any { it === hovered }) return null
        val slot = hovered.get(DataComponents.EQUIPPABLE)?.slot()
        if (slot != null) return equipped.firstOrNull { it.get(DataComponents.EQUIPPABLE)?.slot() == slot }
        val type = ItemTags.weaponType(hovered)
        if (type >= 0) {
            if (!compareWeapons) return null
            val pool = ArrayList(equipped).also { pool -> (0 until 9).forEach { addUnique(pool, player.inventory.getItem(it)) } }
            val weapons = pool.filter { it !== hovered && ItemTags.weaponType(it) >= 0 }
            return weapons.firstOrNull { ItemTags.weaponType(it) == type } ?: weapons.firstOrNull()
        }
        return equipped.filter { it !== hovered }
            .map { it to statsOf(it).keys.count { key -> key in hoveredStats } }
            .filter { it.second > 0 }
            .maxByOrNull { it.second }?.first
    }

    private fun verdict(up: Int, down: Int) = when {
        up == 0 && down == 0 -> "Identical"
        down == 0 -> "Upgrade"
        up == 0 -> "Downgrade"
        else -> "Mixed: $up up, $down down"
    }

    private fun number(v: Double) = if (v == Math.rint(v)) v.toLong().toString() else ((v * 100).roundToLong() / 100.0).toString()
}
