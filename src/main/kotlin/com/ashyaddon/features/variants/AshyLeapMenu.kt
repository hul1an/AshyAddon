package com.ashyaddon.features.variants

import com.ashyaddon.utils.InvActions
import com.ashyaddon.events.TickStartEvent
import com.ashyaddon.utils.ashyMessage
import com.odtheking.odin.clickgui.settings.RenderableSetting.Companion.withDependency
import com.odtheking.odin.clickgui.settings.impl.BooleanSetting
import com.odtheking.odin.clickgui.settings.impl.SelectorSetting
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Category
import com.odtheking.odin.features.Module
import com.odtheking.odin.utils.clickSlot
import com.odtheking.odin.utils.noControlCodes
import com.odtheking.odin.utils.skyblock.dungeon.DungeonClass
import com.odtheking.odin.utils.skyblock.dungeon.DungeonUtils
import com.odtheking.odin.utils.skyblock.dungeon.M7Phases
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen

/** Left click your leap in a P3 section and it opens the menu and leaps to the class you set for that section. */
object AshyLeapMenu : Module(
    name = "(A) Leap Menu",
    category = Category.DUNGEON,
    description = "Left click your Spirit Leap in each P3 section to leap straight to a chosen class."
) {
    private enum class Leap(private val label: String, val clazz: DungeonClass) {
        ARCHER("Archer", DungeonClass.ARCHER), BERSERK("Berserk", DungeonClass.BERSERK), HEALER("Healer", DungeonClass.HEALER),
        MAGE("Mage", DungeonClass.MAGE), TANK("Tank", DungeonClass.TANK);
        override fun toString() = label
    }

    private val ee2 by BooleanSetting("EE2", false, desc = "Left clicking your leap in the first terminals section leaps to this class.")
    private val ee2Class by SelectorSetting("EE2 Class", Leap.ARCHER, desc = "Who you leap to from the first section.").withDependency { ee2 }
    private val ee3 by BooleanSetting("EE3", false, desc = "Left clicking your leap in the second terminals section leaps to this class.")
    private val ee3Class by SelectorSetting("EE3 Class", Leap.ARCHER, desc = "Who you leap to from the second section.").withDependency { ee3 }
    private val outCore by BooleanSetting("Out Core", false, desc = "Left clicking your leap in the third terminals section leaps to this class.")
    private val outCoreClass by SelectorSetting("Out Core Class", Leap.ARCHER, desc = "Who you leap to from the third section.").withDependency { outCore }
    private val inCore by BooleanSetting("In Core", false, desc = "Left clicking your leap in the fourth terminals section leaps to this class.")
    private val inCoreClass by SelectorSetting("In Core Class", Leap.ARCHER, desc = "Who you leap to from the fourth section.").withDependency { inCore }

    private const val CLICK_GAP_MS = 500L
    private const val MENU_WAIT_TICKS = 30
    private var lastClickMs = 0L
    private var pendingName: String? = null
    private var waited = 0

    init {
        on<TickStartEvent> {
            val self = mc.player ?: return@on
            pendingName?.let { name ->
                if (++waited > MENU_WAIT_TICKS) return@on run { pendingName = null }
                val screen = mc.gui.screen() as? AbstractContainerScreen<*> ?: return@on
                if (screen.title.string !in setOf("Spirit Leap", "Teleport to Player")) return@on
                val slot = screen.menu.slots.subList(11, 16).firstOrNull { it.item.hoverName.string.substringAfter(' ').equals(name, true) } ?: return@on
                if (!InvActions.ready(100, 100)) return@on
                self.clickSlot(slot.index)
                pendingName = null
                return@on
            }
            val target = target() ?: return@on
            if (mc.gui.screen() != null || !holdingLeap()) return@on
            var clicked = false
            while (mc.options.keyAttack.consumeClick()) clicked = true
            if (!clicked) return@on
            val now = System.currentTimeMillis()
            if (now - lastClickMs < CLICK_GAP_MS) return@on
            lastClickMs = now
            val mate = DungeonUtils.dungeonTeammatesNoSelf.firstOrNull { it.clazz == target.clazz && !it.isDead }
                ?: return@on ashyMessage("No living $target to leap to.")
            pendingName = mate.name
            waited = 0
            mc.startUseItem()
        }
    }

    private fun holdingLeap(): Boolean {
        val name = mc.player?.mainHandItem?.hoverName?.string?.noControlCodes ?: return false
        return "Spirit Leap" in name || "Infinileap" in name
    }

    private fun target(): Leap? {
        if (DungeonUtils.getF7Phase() != M7Phases.P3) return null
        val self = mc.player ?: return null
        val x = self.x
        val z = self.z
        return when {
            x in 89.0..113.0 && z in 30.0..122.0 -> ee2Class.takeIf { ee2 }
            x in 19.0..111.0 && z in 121.0..145.0 -> ee3Class.takeIf { ee3 }
            x in -6.0..19.0 && z in 51.0..143.0 -> outCoreClass.takeIf { outCore }
            x in -2.0..90.0 && z in 27.0..51.0 -> inCoreClass.takeIf { inCore }
            else -> null
        }
    }
}
