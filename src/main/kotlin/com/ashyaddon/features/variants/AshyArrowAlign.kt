package com.ashyaddon.features.variants

import com.ashyaddon.events.TickStartEvent
import com.ashyaddon.events.WorldChangeEvent
import com.ashyaddon.utils.RotationUtils
import com.ashyaddon.utils.SilentAim
import com.odtheking.odin.clickgui.settings.RenderableSetting.Companion.withDependency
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
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.decoration.ItemFrame
import net.minecraft.world.item.Items
import net.minecraft.world.phys.EntityHitResult
import net.minecraft.world.phys.Vec3

/** Turns the P3 arrow device's frames to the matching known solution, in reach, several clicks at once. */
object AshyArrowAlign : Module(
    name = "Ashy Arrow Align",
    category = Category.BOSS,
    description = "Solves the P3 arrow device for you."
) {
    private enum class Mode(private val label: String) {
        AURA("Aura"), SINGLE("Single Click");
        override fun toString() = label
    }

    private val mode by SelectorSetting("Mode", Mode.AURA, desc = "Aura works the whole device. Single Click finishes each frame you click.")
    private val clickDelay by NumberSetting("Click Delay", 0, 0..3, 1, desc = "Ticks to wait between frames. Zero clicks every tick.", unit = "t").withDependency { mode == Mode.AURA }
    private val dungeonsOnly by BooleanSetting("Dungeons Only", true, desc = "Only works in floor seven phase three.")

    private val FRAME_GRID_CORNER = BlockPos(-2, 120, 75)
    private val DEVICE_CENTER = Vec3(0.0, 120.0, 77.0)
    private const val PREDICTION_MS = 1000L
    private const val REACH = 4.0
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

    private val clickedFrames = HashSet<Int>()
    private val clicksRemaining = HashMap<Int, Int>()
    private val recentClicks = HashMap<Int, Long>()
    private var frameRotations: MutableList<Int>? = null
    private var ticksSinceLastClick = 0
    private var atDevice = false

    init {
        UseEntityCallback.EVENT.register { player, _, _, entity, _ ->
            if (enabled && mode == Mode.SINGLE && atDevice && player === mc.player && entity is ItemFrame && entity.item.item == Items.ARROW) singleClick(entity)
            InteractionResult.PASS
        }
        on<TickStartEvent> {
            val player = mc.player ?: return@on
            val level = mc.level ?: return@on
            if (!phaseThree(player)) return@on run { atDevice = false }
            atDevice = atDevice(player)
            if (!atDevice) return@on clickedFrames.clear()
            if (mode != Mode.AURA) return@on
            updateSolver(level)
            if (clickDelay > 0 && ++ticksSinceLastClick < clickDelay) return@on
            val eye = player.getEyePosition(1f)
            for (frame in arrowFrames(level)) {
                if (frame.id in clickedFrames || eye.distanceTo(frame.position()) > 4.5) continue
                val index = frameIndex(frame).takeIf { it != -1 } ?: continue
                val left = clicksRemaining[index]?.takeIf { it > 0 } ?: continue
                if (!interact(player, frame)) continue
                repeat(left - 1) { interact(player, frame) }
                clickedFrames.add(frame.id)
                predict(index, left)
                ticksSinceLastClick = 0
                return@on
            }
        }
        on<WorldChangeEvent> { reset() }
    }

    override fun onDisable() {
        reset()
        super.onDisable()
    }

    private fun singleClick(frame: ItemFrame) {
        val index = frameIndex(frame).takeIf { it != -1 } ?: return
        val now = System.currentTimeMillis()
        if (recentClicks[index]?.let { now - it < PREDICTION_MS } == true) return
        recentClicks[index] = now
        updateSolver(mc.level ?: return)
        val total = clicksRemaining[index] ?: return
        // this click is the first one; send the rest the same way
        repeat(total - 1) { mc.startUseItem() }
        predict(index, total)
        clickedFrames.add(frame.id)
    }

    private fun predict(index: Int, clicks: Int) {
        recentClicks[index] = System.currentTimeMillis()
        frameRotations?.let { it[index] = (it[index] + clicks) % 8 }
        clicksRemaining.remove(index)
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

    private fun interact(player: LocalPlayer, frame: ItemFrame): Boolean {
        val sentEye = SilentAim.sentEye(player)
        val reach = frame.boundingBox.inflate(frame.bbWidth.toDouble())
        val distance = if (reach.contains(sentEye)) 0.0 else RotationUtils.closestPoint(reach, sentEye).distanceTo(sentEye)
        if (distance >= REACH) return false
        val box = frame.boundingBox
        val hit = box.clip(player.eyePosition, box.center).orElse(null) ?: return false
        mc.gameMode?.interact(player, frame, EntityHitResult(frame, hit), InteractionHand.MAIN_HAND) ?: return false
        return true
    }

    private fun reset() {
        clickedFrames.clear()
        ticksSinceLastClick = 0
        atDevice = false
        clicksRemaining.clear()
        frameRotations = null
        recentClicks.clear()
    }
}
