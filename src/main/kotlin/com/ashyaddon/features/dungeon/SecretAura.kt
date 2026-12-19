package com.ashyaddon.features.dungeon

import com.ashyaddon.utils.ClickGuard
import com.ashyaddon.events.TickStartEvent
import com.ashyaddon.events.WorldChangeEvent
import com.ashyaddon.utils.RotationUtils
import com.ashyaddon.utils.SilentAim
import com.ashyaddon.utils.SilentSwap
import com.odtheking.odin.clickgui.settings.RenderableSetting.Companion.withDependency
import com.odtheking.odin.clickgui.settings.impl.BooleanSetting
import com.odtheking.odin.clickgui.settings.impl.NumberSetting
import com.odtheking.odin.clickgui.settings.impl.SelectorSetting
import com.odtheking.odin.clickgui.settings.impl.StringSetting
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Category
import com.odtheking.odin.features.Module
import com.odtheking.odin.utils.noControlCodes
import com.odtheking.odin.utils.skyblock.dungeon.DungeonUtils
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.player.LocalPlayer
import net.minecraft.core.BlockPos
import net.minecraft.sounds.SoundEvents
import net.minecraft.world.level.block.AbstractSkullBlock
import net.minecraft.world.level.block.ChestBlock
import net.minecraft.world.level.block.LeverBlock
import net.minecraft.world.level.block.entity.SkullBlockEntity
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import kotlin.math.ceil

object SecretAura : Module(
    name = "(A) Secret Aura",
    category = Category.DUNGEON,
    description = "Clicks chests, levers and essence heads for you in dungeons."
) {
    private enum class Mode(private val label: String) {
        NEARBY("Nearby"), TRIGGERBOT("Triggerbot");
        override fun toString() = label
    }

    private val mode by SelectorSetting("Targeting", Mode.NEARBY, desc = "Nearby clicks every secret in reach. Triggerbot clicks the secret under your crosshair.")
    private val clickDelay by NumberSetting("Click Delay", 150, 0..1000, 10, desc = "How long it waits between clicks.", unit = "ms").withDependency { mode == Mode.NEARBY }
    private val triggerDelay by NumberSetting("Trigger Delay", 100, 0..1000, 10, desc = "How long your crosshair has to rest on a secret before it clicks it.", unit = "ms").withDependency { mode == Mode.TRIGGERBOT }
    private val reach by NumberSetting("Interact Reach", 4.5, 2.0..4.5, 0.1, desc = "Maximum distance for chests and levers.", unit = "m")
    private val headReach by NumberSetting("Head Reach", 4.5, 2.0..4.5, 0.1, desc = "Maximum distance for essence heads.", unit = "m")
    private val bossReach by NumberSetting("Boss Reach", 4.5, 2.0..4.5, 0.1, desc = "Maximum reach inside a boss arena.", unit = "m")
    private val item by StringSetting("Safe Held Item", "Dungeonbreaker", 64, desc = "Item to hold while it clicks, so no ability goes off. Part of the name is enough. Empty clicks with whatever you hold.", placeholder = "")
    private val retryHeads by BooleanSetting("Retry Heads", true, desc = "Clicks an essence head again if it's still there a few seconds later.")

    private const val RETRY_MS = 3000L
    private const val AIM_TIMEOUT_TICKS = 10
    private val BLACKLISTED_ROOMS = setOf("Water Board", "Three Weirdos")
    // wither essence and redstone key heads
    private val SECRET_HEADS = setOf("2865274b-3097-394e-8149-ec629c72d850", "e0f3e929-869e-3dca-9504-54c666ee6f23", "fed95410-aba1-39df-9b95-1d4f361eb66e")

    private val clicked = HashMap<BlockPos, Long>()
    private var lastClick = 0L
    private var aimed: BlockPos? = null
    private var aimTicks = 0
    private var swapping = false
    private var clickedOnTick = -1
    private var lookTarget: BlockPos? = null
    private var lookSince = 0L
    private var firedOn: BlockPos? = null

    init {
        on<TickStartEvent> {
            val self = mc.player ?: return@on dropAim()
            val level = mc.level ?: return@on dropAim()
            if (!DungeonUtils.inDungeons || mc.gui.screen() != null || DungeonUtils.currentRoomName in BLACKLISTED_ROOMS) return@on dropAim()
            if (mode == Mode.TRIGGERBOT) triggerTick(level, self) else nearbyTick(level, self)
        }
        on<WorldChangeEvent> {
            clicked.clear()
            dropAim()
        }
    }

    override fun onDisable() {
        clicked.clear()
        dropAim()
        super.onDisable()
    }

    private fun interactReach() = if (DungeonUtils.inBoss) bossReach else reach

    private fun triggerTick(level: ClientLevel, self: LocalPlayer) {
        dropAim()
        val pos = crosshair()?.blockPos?.takeIf { wanted(level, it) && inReach(level, SilentAim.sentEye(self), it) }
        val now = System.currentTimeMillis()
        if (pos != lookTarget) {
            lookTarget = pos
            lookSince = now
            firedOn = null
        }
        if (pos == null || pos == firedOn || swapping || now - lookSince < triggerDelay) return
        click(self, pos) { crosshair()?.takeIf { it.blockPos == pos } }
    }

    private fun crosshair() = (mc.hitResult as? BlockHitResult)?.takeIf { it.type == HitResult.Type.BLOCK }

    private fun nearbyTick(level: ClientLevel, self: LocalPlayer) {
        if (clickedOnTick >= 0) {
            // the aim stays through the movement packet that follows the click
            if (self.tickCount == clickedOnTick) return
            dropAim()
        }
        val eye = SilentAim.sentEye(self)
        val target = aimed
        if (target == null) {
            if (System.currentTimeMillis() - lastClick < clickDelay) return
            val next = nextTarget(level, self, eye) ?: return
            if (turn(level, self, next)) aimed = next
            return
        }
        if (!SilentAim.heldBy(this) || ++aimTicks > AIM_TIMEOUT_TICKS || !wanted(level, target) || !inReach(level, eye, target)) {
            lastClick = System.currentTimeMillis()
            return dropAim()
        }
        if (!swapping && RotationUtils.sentBlockHit(self, target, limit(level, target)) != null)
            click(self, target) { if (aimed == target) RotationUtils.sentBlockHit(self, target, limit(level, target)) else null }
        turn(level, self, target)
    }

    private fun turn(level: ClientLevel, self: LocalPlayer, target: BlockPos): Boolean {
        val look = RotationUtils.look(self.eyePosition, RotationUtils.aimPoint(self.eyePosition, box(level, target), limit(level, target)))
        val yaw = RotationUtils.mouseStep(self.yRotLast, RotationUtils.continuous(self, look[0]))
        return SilentAim.set(yaw, RotationUtils.mouseStep(self.xRotLast, look[1]).coerceIn(-90f, 90f), this)
    }

    private fun nextTarget(level: ClientLevel, self: LocalPlayer, eye: Vec3): BlockPos? {
        val range = ceil(maxOf(interactReach(), headReach)).toInt()
        val origin = BlockPos.containing(eye)
        return BlockPos.betweenClosed(origin.offset(-range, -range, -range), origin.offset(range, range, range))
            .filter { wanted(level, it) && inReach(level, eye, it) && seen(level, self, it) }
            .minByOrNull { eye.distanceToSqr(Vec3.atCenterOf(it)) }?.immutable()
    }

    private fun wanted(level: ClientLevel, pos: BlockPos): Boolean {
        val block = level.getBlockState(pos).block
        val skull = block is AbstractSkullBlock
        if (block !is ChestBlock && block !is LeverBlock && !skull) return false
        if (skull && !secretHead(level, pos)) return false
        val at = clicked[pos] ?: return true
        return skull && retryHeads && System.currentTimeMillis() - at >= RETRY_MS
    }

    private fun secretHead(level: ClientLevel, pos: BlockPos): Boolean {
        val owner = (level.getBlockEntity(pos) as? SkullBlockEntity)?.ownerProfile ?: return false
        return owner.partialProfile().id().toString() in SECRET_HEADS
    }

    private fun shape(level: ClientLevel, pos: BlockPos) = level.getBlockState(pos).getShape(level, pos)

    private fun box(level: ClientLevel, pos: BlockPos): AABB = shape(level, pos).let { if (it.isEmpty) AABB(pos) else it.bounds().move(pos) }

    private fun inReach(level: ClientLevel, eye: Vec3, pos: BlockPos): Boolean {
        return eye.distanceTo(RotationUtils.closestPoint(box(level, pos), eye)) <= limit(level, pos)
    }

    private fun limit(level: ClientLevel, pos: BlockPos): Double {
        val set = if (level.getBlockState(pos).block is AbstractSkullBlock) headReach else interactReach()
        return minOf(set, mc.player?.blockInteractionRange() ?: set)
    }

    private fun seen(level: ClientLevel, self: LocalPlayer, pos: BlockPos): Boolean {
        val eye = self.eyePosition
        val hit = RotationUtils.clip(self, eye, RotationUtils.aimPoint(eye, box(level, pos), limit(level, pos)))
        return hit.type == HitResult.Type.MISS || hit.blockPos == pos
    }

    /** Clicks [target] with the safe item, a tick after swapping to it; [aim] is asked for the hit when the click goes out. */
    private fun click(self: LocalPlayer, target: BlockPos, aim: () -> BlockHitResult?) {
        val wanted = item.trim()
        val slot = if (wanted.isEmpty() || DungeonUtils.inBoss) self.inventory.selectedSlot
        else (0..8).firstOrNull { self.inventory.getItem(it).hoverName.string.noControlCodes.contains(wanted, true) } ?: return
        if (slot == self.inventory.selectedSlot) return fire(self, target, aim())
        if (self.isUsingItem || !SilentSwap.free()) return
        swapping = SilentSwap.useSlot(slot, {
            swapping = false
            fire(self, target, aim())
        }, { swapping = false })
    }

    private fun fire(self: LocalPlayer, target: BlockPos, hit: BlockHitResult?) {
        if (hit == null || !ClickGuard.useOn(hit)) return
        clicked[target] = System.currentTimeMillis()
        lastClick = System.currentTimeMillis()
        firedOn = target
        if (aimed != null) clickedOnTick = self.tickCount
        self.playSound(SoundEvents.NOTE_BLOCK_PLING.value(), 0.1f, 1f)
    }

    private fun dropAim() {
        val self = mc.player
        if (self != null && SilentAim.heldBy(this)) {
            // keep the camera yaw continuous with what the server last saw
            val shift = RotationUtils.continuous(self, self.yRot) - self.yRot
            self.yRot += shift
            self.yRotO += shift
        }
        SilentAim.release(this)
        aimed = null
        aimTicks = 0
        clickedOnTick = -1
    }
}
