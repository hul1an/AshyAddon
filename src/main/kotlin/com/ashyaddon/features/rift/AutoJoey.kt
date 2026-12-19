package com.ashyaddon.features.rift

import com.ashyaddon.utils.SilentAim
import com.ashyaddon.utils.RotationUtils
import com.ashyaddon.utils.Hotbar
import com.ashyaddon.utils.ClickGuard
import com.ashyaddon.Categories
import com.ashyaddon.events.TickStartEvent
import com.ashyaddon.utils.InvActions
import com.ashyaddon.utils.ItemTags
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Module
import com.odtheking.odin.utils.skyblock.Island
import com.odtheking.odin.utils.skyblock.LocationUtils
import kotlin.math.max
import net.minecraft.client.player.LocalPlayer
import net.minecraft.core.BlockPos
import net.minecraft.world.InteractionHand
import net.minecraft.world.inventory.ContainerInput
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.component.SwingAnimation
import net.minecraft.world.level.block.BasePressurePlateBlock
import net.minecraft.world.phys.AABB

/** Hitting Joey's plate with a hot dog in hand hands it over; this cycles through every hot dog you carry. */
object AutoJoey : Module(
    name = "(A) Auto Joey",
    category = Categories.RIFT,
    description = "In the Hot Dog Contest, next to Joey's plate, moves your hot dogs into the hotbar and hands them over one after another."
) {
    private const val HOT_DOG_ID = "HOT_DOG"
    private const val RETRY_TICKS = 10L
    private const val RANGE = 2.0
    private const val FIRST_HOTBAR = 36

    private var tick = 0L
    private var refilling = false
    private val clickedAt = LongArray(9) { Long.MIN_VALUE / 2 }

    init {
        on<TickStartEvent> {
            tick++
            val self = mc.player ?: return@on
            if (mc.level == null || mc.gui.screen() != null || !LocationUtils.isCurrentArea(Island.Rift)) return@on stop()
            if ((0 until 36).none { isHotDog(self.inventory.getItem(it)) }) return@on stop()
            val plate = nearestPlate(self) ?: return@on stop()
            if (refill(self) || !InvActions.ready()) return@on SilentAim.release(this@AutoJoey)
            val held = self.inventory.selectedSlot
            if (!due(self, held)) {
                // the hit waits for the next tick, when the server has the new slot
                return@on Hotbar.select((0 until 9).firstOrNull { due(self, it) } ?: return@on)
            }
            val reach = self.blockInteractionRange()
            val hit = if (SilentAim.heldBy(this@AutoJoey)) RotationUtils.sentBlockHit(self, plate, reach) else null
            val shape = self.level().getBlockState(plate).getShape(self.level(), plate)
            val look = RotationUtils.look(self.eyePosition, RotationUtils.aimPoint(self.eyePosition, if (shape.isEmpty) AABB(plate) else shape.bounds().move(plate), reach))
            if (!SilentAim.set(RotationUtils.continuous(self, look[0]), look[1], this@AutoJoey) || hit == null || ClickGuard.blocksPackets()) return@on
            mc.gameMode?.startDestroyBlock(plate, hit.direction)
            self.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT, false)
            clickedAt[held] = tick
        }
    }

    private fun due(self: LocalPlayer, slot: Int) = isHotDog(self.inventory.getItem(slot)) && tick - clickedAt[slot] >= RETRY_TICKS

    private fun stop() {
        SilentAim.release(this)
        refilling = false
    }

    override fun onDisable() {
        stop()
        clickedAt.fill(Long.MIN_VALUE / 2)
        super.onDisable()
    }

    /** Swaps bag hot dogs into the hotbar once the hotbar has none left; only while standing still, like a player would. */
    private fun refill(self: LocalPlayer): Boolean {
        val menu = self.inventoryMenu
        if (self.containerMenu !== menu || !menu.carried.isEmpty) return false
        val targets = (0 until 9).filter { !isHotDog(menu.getSlot(FIRST_HOTBAR + it).item) }
        if (targets.size == 9) refilling = true
        val source = (9 until 36).firstOrNull { isHotDog(menu.getSlot(it).item) }
        if (!refilling || source == null || targets.isEmpty()) return false.also { refilling = false }
        val motion = self.deltaMovement
        if (!self.onGround() || self.isSprinting || motion.x * motion.x + motion.z * motion.z >= 1.0E-4) return true
        if (!InvActions.ready()) return true
        val hotbar = targets.firstOrNull { menu.getSlot(FIRST_HOTBAR + it).item.isEmpty } ?: targets.first()
        InvActions.click(menu.containerId, source, hotbar, ContainerInput.SWAP)
        InvActions.mark(90, 80)
        clickedAt[hotbar] = Long.MIN_VALUE / 2
        return true
    }

    private fun nearestPlate(self: LocalPlayer): BlockPos? {
        val level = mc.level ?: return null
        val body = self.boundingBox
        var best: BlockPos? = null
        var bestSq = RANGE * RANGE
        for (pos in BlockPos.betweenClosed(BlockPos.containing(body.minX - RANGE, body.minY - RANGE, body.minZ - RANGE), BlockPos.containing(body.maxX + RANGE, body.maxY + RANGE, body.maxZ + RANGE))) {
            val state = level.getBlockState(pos)
            if (state.block !is BasePressurePlateBlock) continue
            val shape = state.getShape(level, pos)
            val gapSq = gapSq(body, if (shape.isEmpty) AABB(pos) else shape.bounds().move(pos))
            if (gapSq <= bestSq) {
                best = pos.immutable()
                bestSq = gapSq
            }
        }
        return best
    }

    private fun gapSq(a: AABB, b: AABB): Double {
        val dx = max(0.0, max(a.minX - b.maxX, b.minX - a.maxX))
        val dy = max(0.0, max(a.minY - b.maxY, b.minY - a.maxY))
        val dz = max(0.0, max(a.minZ - b.maxZ, b.minZ - a.maxZ))
        return dx * dx + dy * dy + dz * dz
    }

    private fun isHotDog(stack: ItemStack) = !stack.isEmpty && ItemTags.skyblockId(stack) == HOT_DOG_ID
}
