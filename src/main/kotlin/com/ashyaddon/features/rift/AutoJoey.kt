package com.ashyaddon.features.rift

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
import net.minecraft.core.Direction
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
    // ticks to let a hotbar refill land before clicking again
    private const val SETTLE_TICKS = 2L
    private const val FIRST_HOTBAR = 36

    private var tick = 0L
    private var burstAt = Long.MIN_VALUE / 2
    private val clickedAt = LongArray(9) { Long.MIN_VALUE / 2 }

    init {
        on<TickStartEvent> {
            tick++
            val self = mc.player ?: return@on
            val gameMode = mc.gameMode ?: return@on
            if (mc.level == null || mc.gui.screen() != null || !LocationUtils.isCurrentArea(Island.Rift)) return@on
            if ((0 until 36).none { isHotDog(self.inventory.getItem(it)) }) return@on
            val plate = nearestPlate(self) ?: return@on
            if (refill(self)) return@on
            if (tick - burstAt < SETTLE_TICKS) return@on
            for (slot in 0 until 9) {
                if (!isHotDog(self.inventory.getItem(slot)) || tick - clickedAt[slot] < RETRY_TICKS) continue
                self.inventory.selectedSlot = slot
                gameMode.ensureHasSentCarriedItem()
                gameMode.startDestroyBlock(plate, Direction.UP)
                self.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT, false)
                clickedAt[slot] = tick
                return@on
            }
        }
    }

    override fun onDisable() {
        clickedAt.fill(Long.MIN_VALUE / 2)
        super.onDisable()
    }

    /** Swaps bag hot dogs into the hotbar once the hotbar has none left; only while standing still, like a player would. */
    private fun refill(self: LocalPlayer): Boolean {
        val menu = self.inventoryMenu
        if (self.containerMenu !== menu || !menu.carried.isEmpty) return false
        if ((FIRST_HOTBAR until FIRST_HOTBAR + 9).any { isHotDog(menu.getSlot(it).item) }) return false
        val sources = (9 until 36).filter { isHotDog(menu.getSlot(it).item) }
        if (sources.isEmpty()) return false
        val motion = self.deltaMovement
        if (!self.onGround() || self.isSprinting || motion.x * motion.x + motion.z * motion.z >= 1.0E-4) return true
        val targets = (0 until 9).sortedBy { if (menu.getSlot(FIRST_HOTBAR + it).item.isEmpty) 0 else 1 }
        sources.zip(targets).forEach { (source, hotbar) -> InvActions.click(menu.containerId, source, hotbar, ContainerInput.SWAP) }
        burstAt = tick
        clickedAt.fill(Long.MIN_VALUE / 2)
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
