package com.ashyaddon.features.variants

import net.minecraft.world.phys.HitResult
import com.ashyaddon.utils.ClickGuard
import com.ashyaddon.events.TickStartEvent
import com.ashyaddon.events.WorldChangeEvent
import com.ashyaddon.utils.RotationUtils
import com.ashyaddon.utils.SilentAim
import com.odtheking.odin.clickgui.settings.impl.BooleanSetting
import com.odtheking.odin.clickgui.settings.impl.NumberSetting
import com.odtheking.odin.clickgui.settings.impl.SelectorSetting
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Category
import com.odtheking.odin.features.Module
import com.odtheking.odin.utils.skyblock.dungeon.DungeonUtils
import net.fabricmc.fabric.api.event.player.UseEntityCallback
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.player.LocalPlayer
import net.minecraft.core.BlockPos
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.decoration.ItemFrame
import net.minecraft.world.item.Items
import net.minecraft.world.phys.EntityHitResult
import net.minecraft.world.phys.Vec3

/** Turns the P3 arrow device's frames to the matching known solution, in reach, one click a tick. */
object AshyArrowAlign : Module(
    name = "(A) Arrow Align",
    category = Category.BOSS,
    description = "Solves the P3 arrow device for you."
) {
    private enum class Mode(private val label: String) {
        AURA("Aura"), SINGLE("Single Click");
        override fun toString() = label
    }

    private val mode by SelectorSetting("Mode", Mode.AURA, desc = "Aura works the whole device. Single Click finishes each frame you click.")
    private val clickDelay by NumberSetting("Click Delay", 2, 1..5, 1, desc = "Ticks between clicks. One clicks every tick.", unit = "t")
    private val dungeonsOnly by BooleanSetting("Dungeons Only", true, desc = "Only works in floor seven phase three.")

    private val FRAME_GRID_CORNER = BlockPos(-2, 120, 75)
    private val DEVICE_CENTER = Vec3(0.0, 120.0, 77.0)
    private const val PREDICTION_MS = 1000L
    private val SOLUTIONS = arrayOf(
        intArrayOf(7, 7, -1, -1, -1, 1, -1, -1, -1, -1, 1, 3, 3, 3, 3, -1, -1, -1, -1, 1, -1, -1, -1, 7, 1),
        intArrayOf(-1, -1, 7, 7, 5, -1, 7, 1, -1, 5, -1, -1, -1, -1, -1, -1, 7, 5, -1, 1, -1, -1, 7, 7, 1),
        intArrayOf(7, 7, -1, -1, -1, 1, -1, -1, -1, -1, 1, 3, -1, 7, 5, -1, -1, -1, -1, 5, -1, -1, -1, 3, 3),
        intArrayOf(5, 3, 3, 3, -1, 5, -1, -1, -1, -1, 7, 7, -1, -1, -1, 1, -1, -1, -1, -1, 1, 3, 3, 3, -1),
        intArrayOf(5, 3, 3, 3, 3, 5, -1, -1, -1, 1, 7, 7, -1, -1, 1, -1, -1, -1, -1, 1, -1, 7, 7, 7, 1),
        intArrayOf(7, 7, 7, 7, -1, 1, -1, -1, -1, -1, 1, 3, 3, 3, 3, -1, -1, -1, -1, 1, -1, 7, 7, 7, 1),
        intArrayOf(-1, -1, -1, -1, -1, 1, -1, 1, -1, 1, 1, -1, 1, -1, 1, 1, -1, 1, -1, 1, -1, -1, -1, -1, -1),
        intArrayOf(-1, -1, -1, -1, -1, 1, 3, 3, 3, 3, -1, -1, -1, -1, 1, 7, 7, 7, 7, 1, -1, -1, -1, -1, -1),
        intArrayOf(-1, -1, -1, -1, -1, -1, 1, -1, 1, -1, 7, 1, 7, 1, 3, 1, -1, 1, -1, 1, -1, -1, -1, -1, -1)
    )

    private val clicksRemaining = HashMap<Int, Int>()
    private val recentClicks = HashMap<Int, Long>()
    private var frameRotations: MutableList<Int>? = null
    private var ticksSinceLastClick = 0
    private var atDevice = false
    private var single = -1
    private var aimedAt = -1

    init {
        UseEntityCallback.EVENT.register { player, _, _, entity, _ ->
            if (enabled && mode == Mode.SINGLE && atDevice && player === mc.player && entity is ItemFrame && entity.item.item == Items.ARROW) singleClick(entity)
            InteractionResult.PASS
        }
        on<TickStartEvent> {
            val player = mc.player ?: return@on
            val level = mc.level ?: return@on
            atDevice = phaseThree(player) && atDevice(player)
            if (!atDevice || mc.gui.screen() != null) return@on dropAim()
            updateSolver(level)
            ticksSinceLastClick++
            if (mode == Mode.SINGLE) singleTick() else auraTick(player, level)
        }
        on<WorldChangeEvent> { reset() }
    }

    override fun onDisable() {
        reset()
        super.onDisable()
    }

    /** Your own click on a frame, and each one sent after it, counts here. */
    private fun singleClick(frame: ItemFrame) {
        val index = frameIndex(frame).takeIf { it != -1 } ?: return
        if (index != single) updateSolver(mc.level ?: return)
        if (index !in clicksRemaining) return
        single = index
        predict(index)
    }

    private fun singleTick() {
        dropAim()
        if (single == -1) return
        val looked = (mc.hitResult as? EntityHitResult)?.entity as? ItemFrame
        if (looked == null || frameIndex(looked) != single || single !in clicksRemaining) return run { single = -1 }
        if (ticksSinceLastClick >= clickDelay && ClickGuard.settled()) mc.startUseItem()
    }

    private fun auraTick(player: LocalPlayer, level: ClientLevel) {
        val reach = player.entityInteractionRange()
        val eye = player.eyePosition
        val frames = arrowFrames(level).filter { frameIndex(it) in clicksRemaining && inReach(player, eye, it, reach) }
        val frame = frames.firstOrNull { frameIndex(it) == aimedAt } ?: frames.firstOrNull() ?: return dropAim()
        val index = frameIndex(frame)
        val at = if (index == aimedAt && SilentAim.heldBy(this)) RotationUtils.sentHit(player, frame.boundingBox, reach) else null
        val look = RotationUtils.look(eye, RotationUtils.aimPoint(eye, frame.boundingBox, reach))
        if (!SilentAim.set(RotationUtils.continuous(player, look[0]), look[1], this)) return
        aimedAt = index
        if (at != null && ticksSinceLastClick >= clickDelay && ClickGuard.useOn(EntityHitResult(frame, at))) predict(index)
    }

    private fun inReach(player: LocalPlayer, eye: Vec3, frame: ItemFrame, reach: Double): Boolean {
        val box = frame.boundingBox
        if (RotationUtils.closestPoint(box, eye).distanceTo(eye) > reach) return false
        val face = box.clip(eye, RotationUtils.aimPoint(eye, box, reach)).orElse(null) ?: return false
        return RotationUtils.clip(player, eye, face).type == HitResult.Type.MISS
    }

    private fun dropAim() {
        SilentAim.release(this)
        aimedAt = -1
    }

    private fun predict(index: Int) {
        recentClicks[index] = System.currentTimeMillis()
        ticksSinceLastClick = 0
        frameRotations?.let { it[index] = (it[index] + 1) % 8 }
        val left = (clicksRemaining[index] ?: 1) - 1
        if (left > 0) clicksRemaining[index] = left else clicksRemaining.remove(index)
    }

    private fun phaseThree(player: LocalPlayer): Boolean {
        val y = player.y
        if (y <= 100.0 || y > 155.0) return false
        return !dungeonsOnly || (DungeonUtils.isFloor(7) && DungeonUtils.inBoss)
    }

    private fun atDevice(player: LocalPlayer): Boolean {
        val pos = player.position()
        return pos.distanceToSqr(DEVICE_CENTER) < 25.0 || (pos.y in 116.0..119.0 && pos.x in -2.0..2.0 && pos.z in 78.0..81.0)
    }

    private fun frameIndex(frame: ItemFrame): Int {
        val pos = frame.blockPosition()
        if (pos.x != FRAME_GRID_CORNER.x) return -1
        val index = pos.y - FRAME_GRID_CORNER.y + (pos.z - FRAME_GRID_CORNER.z) * 5
        return if (index in 0 until 25) index else -1
    }

    private fun arrowFrames(level: ClientLevel) = level.entitiesForRendering().filterIsInstance<ItemFrame>().filter { it.item.item == Items.ARROW }

    /** Rotations of the 25 frames, -1 where there's no arrow; frames clicked in the last second keep their predicted rotation. */
    private fun readFrames(level: ClientLevel): MutableList<Int> {
        val frames = arrowFrames(level)
        if (frames.isEmpty()) return MutableList(25) { -1 }
        val now = System.currentTimeMillis()
        return MutableList(25) { index ->
            val predicted = recentClicks[index]?.let { now - it < PREDICTION_MS } == true
            frameRotations?.takeIf { predicted }?.get(index)
                ?: frames.firstOrNull { it.blockPosition() == FRAME_GRID_CORNER.offset(0, index % 5, index / 5) }?.rotation ?: -1
        }
    }

    private fun updateSolver(level: ClientLevel) {
        clicksRemaining.clear()
        val rotations = readFrames(level)
        frameRotations = rotations
        val solution = SOLUTIONS.firstOrNull { solution -> solution.indices.all { (solution[it] == -1) == (rotations[it] == -1) } } ?: return
        for (i in solution.indices) {
            val clicks = (8 - rotations[i] + solution[i]) % 8
            if (clicks != 0) clicksRemaining[i] = clicks
        }
    }

    private fun reset() {
        dropAim()
        single = -1
        ticksSinceLastClick = 0
        atDevice = false
        clicksRemaining.clear()
        frameRotations = null
        recentClicks.clear()
    }
}
