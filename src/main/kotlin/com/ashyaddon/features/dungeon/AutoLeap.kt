package com.ashyaddon.features.dungeon

import com.ashyaddon.events.TickStartEvent
import com.ashyaddon.events.WorldChangeEvent
import com.ashyaddon.utils.SpiritLeap
import com.ashyaddon.utils.ashyMessage
import com.odtheking.odin.clickgui.settings.RenderableSetting.Companion.withDependency
import com.odtheking.odin.clickgui.settings.impl.BooleanSetting
import com.odtheking.odin.clickgui.settings.impl.SelectorSetting
import com.odtheking.odin.events.MessageEvent
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Category
import com.odtheking.odin.features.Module
import com.odtheking.odin.features.impl.dungeon.map.DungeonScan
import com.odtheking.odin.features.impl.dungeon.map.tile.DoorType
import com.odtheking.odin.utils.noControlCodes
import com.odtheking.odin.utils.skyblock.dungeon.DungeonClass
import com.odtheking.odin.utils.skyblock.dungeon.DungeonUtils
import net.minecraft.client.player.LocalPlayer
import net.minecraft.core.BlockPos
import net.minecraft.world.level.ClipContext
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3

object AutoLeap : Module(
    name = "(A) Auto Leap",
    category = Category.DUNGEON,
    description = "Leaps for you on an energy crystal pickup, a wither door opening, Simon Says or the fourth device."
) {
    private enum class Leap(private val label: String, val clazz: DungeonClass) {
        ARCHER("Archer", DungeonClass.ARCHER), HEALER("Healer", DungeonClass.HEALER), MAGE("Mage", DungeonClass.MAGE),
        TANK("Tank", DungeonClass.TANK), BERSERK("Berserk", DungeonClass.BERSERK);
        override fun toString() = label
    }

    private val crystal by BooleanSetting("Crystal Pickup", false, desc = "Leaps as soon as you pick up an Energy Crystal.")
    private val crystalClass by SelectorSetting("Crystal Class", Leap.ARCHER, desc = "Who the crystal leap goes to.").withDependency { crystal }
    private val autoDecide by BooleanSetting("Auto Decide", false, desc = "Leaps to the nearest teammate to your north instead of the class above. If nobody is north of you, the class is used.").withDependency { crystal }
    private val doorLeap by BooleanSetting("Leap to Door Opener", false, desc = "Leaps to whoever opens a wither door, unless it was you or you're already at an open one.")
    private val afterSs by BooleanSetting("Leap After SS", false, desc = "Leaps once Simon Says is finished.")
    private val ssMine by BooleanSetting("Autoss Finish", true, desc = "Leaps when you finish Simon Says.").withDependency { afterSs }
    private val ssAnyone by BooleanSetting("SS Finish In General", false, desc = "Leaps when anybody finishes Simon Says, not only you.").withDependency { afterSs }
    private val ssClass by SelectorSetting("SS Class", Leap.ARCHER, desc = "Who the leap after Simon Says goes to.").withDependency { afterSs }
    private val afterI4 by BooleanSetting("Leap After I4", false, desc = "Leaps once you finish the fourth device.")
    private val i4Class by SelectorSetting("I4 Class", Leap.ARCHER, desc = "Who the leap after the fourth device goes to.").withDependency { afterI4 }

    private val CRYSTAL_LINE = Regex("^(?:\\[[^]]+] )?(\\w+) picked up an Energy Crystal!")
    private val DOOR_LINE = Regex("^(?:\\[[^]]+] )?(\\w+) opened a (?:WITHER|Blood) door!")
    private val DEVICE_LINE = Regex("^(?:\\[[^]]+] )?(\\w{1,16}) completed a device! \\(\\d+/\\d+\\)")
    private val LAST_OF_SECTION = Regex("(?:completed a device!|activated a terminal!|activated a lever!) \\((\\d+)/\\1\\)$")
    private const val P3_START = "[BOSS] Goldor: Who dares trespass into my domain?"
    private const val GATE_DESTROYED = "The gate has been destroyed!"
    private const val DOOR_Y = 69

    // P3 section, 1 to 4, 0 outside P3; a section ends once its gate is down and its last device is done
    private var section = 0
    private var gateDown = false
    private var sectionDone = false
    private var ssLeapIn = -1

    init {
        on<MessageEvent.Chat> {
            val self = mc.player ?: return@on
            val line = message.noControlCodes.trim()
            val me = self.name.string
            if (doorLeap && "opened a WITHER door!" in line && DungeonUtils.inDungeons) DOOR_LINE.find(line)?.let { opened ->
                val opener = opened.groupValues[1]
                if (!opener.equals(me, true) && !atOpenDoor(self)) leap(opener)
            }
            if (crystal) CRYSTAL_LINE.find(line)?.takeIf { it.groupValues[1].equals(me, true) && f7() }?.let { crystalLeap(self) }
            DEVICE_LINE.find(line)?.let { device ->
                val finisher = device.groupValues[1]
                val mine = finisher.equals(me, true)
                if (afterSs && f7() && section == 1 && (ssAnyone || (mine && ssMine))) ssLeapIn = 1
                if (afterI4 && mine && f7() && self.position().distanceToSqr(63.5, 127.0, 35.5) < 2.25) leapClass(i4Class)
            }
            trackSection(line)
        }

        on<TickStartEvent> {
            if (ssLeapIn >= 0 && --ssLeapIn < 0 && afterSs) leapClass(ssClass)
        }

        on<WorldChangeEvent> {
            section = 0
            ssLeapIn = -1
        }
    }

    private fun f7() = DungeonUtils.inDungeons && DungeonUtils.isFloor(7)

    private fun trackSection(line: String) {
        if (line == P3_START && f7()) {
            section = 1
            gateDown = false
            sectionDone = false
            return
        }
        if (section == 0) return
        if (line == GATE_DESTROYED) gateDown = true
        else if (LAST_OF_SECTION.containsMatchIn(line)) sectionDone = true
        else return
        if (gateDown && sectionDone) {
            section = if (section >= 4) 0 else section + 1
            gateDown = false
            sectionDone = false
        }
    }

    private fun crystalLeap(self: LocalPlayer) {
        if (autoDecide) nearestNorth(self)?.let { return leap(it) }
        leapClass(crystalClass)
    }

    private fun nearestNorth(self: LocalPlayer): String? {
        val level = mc.level ?: return null
        val roster = DungeonUtils.dungeonTeammatesNoSelf.map { it.name.lowercase() }.toSet()
        return level.players().filter { it !== self && (roster.isEmpty() || it.name.string.lowercase() in roster) && it.z - self.z < 0 }
            .minByOrNull { it.distanceToSqr(self) }?.name?.string
    }

    private fun leapClass(target: Leap) {
        val mate = DungeonUtils.dungeonTeammatesNoSelf.firstOrNull { it.clazz == target.clazz && !it.isDead }
            ?: return ashyMessage("No living $target to leap to.")
        leap(mate.name)
    }

    private fun leap(name: String) {
        SpiritLeap.request(name)
    }

    // standing in a wither doorway that's already open and in sight
    private fun atOpenDoor(self: LocalPlayer): Boolean {
        val level = mc.level ?: return false
        return DungeonScan.doors.values.any { door ->
            if (door.type != DoorType.Wither) return@any false
            val centre = Vec3(door.worldX + 0.5, DOOR_Y + 0.5, door.worldZ + 0.5)
            if (self.position().distanceTo(centre) > 5.0) return@any false
            if (level.getBlockState(BlockPos(door.worldX, DOOR_Y, door.worldZ)).`is`(Blocks.COAL_BLOCK)) return@any false
            level.clip(ClipContext(self.eyePosition, centre, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, self)).type == HitResult.Type.MISS
        }
    }
}
