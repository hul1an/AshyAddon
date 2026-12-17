package com.ashyaddon.features.dungeon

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
import net.minecraft.world.InteractionHand
import net.minecraft.world.level.ClipContext
import net.minecraft.world.level.block.AbstractSkullBlock
import net.minecraft.world.level.block.ChestBlock
import net.minecraft.world.level.block.LeverBlock
import net.minecraft.world.level.block.entity.SkullBlockEntity
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import kotlin.math.ceil
import net.minecraft.world.item.component.SwingAnimation
import net.minecraft.network.protocol.game.ServerboundPunchPacket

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
    private val rotate by BooleanSetting("Rotate", true, desc = "Turns your aim to each secret for a moment before clicking it, without moving your camera.").withDependency { mode == Mode.NEARBY }
    private val clickDelay by NumberSetting("Click Delay", 150, 0..1000, 10, desc = "How long it waits between clicks.", unit = "ms").withDependency { mode == Mode.NEARBY }
    private val triggerDelay by NumberSetting("Trigger Delay", 100, 0..1000, 10, desc = "How long your crosshair has to rest on a secret before it clicks it.", unit = "ms").withDependency { mode == Mode.TRIGGERBOT }
    private val reach by NumberSetting("Interact Reach", 5.5, 2.0..6.0, 0.1, desc = "Maximum distance for chests and levers.", unit = "m")
    private val headReach by NumberSetting("Head Reach", 4.5, 2.0..6.0, 0.1, desc = "Maximum distance for essence heads.", unit = "m")
    private val bossReach by NumberSetting("Boss Reach", 5.5, 2.0..6.0, 0.1, desc = "Maximum reach inside a boss arena.", unit = "m")
    private val item by StringSetting("Safe Held Item", "Dungeonbreaker", 64, desc = "Item to hold while it clicks, so no ability goes off. Part of the name is enough. Empty clicks with whatever you hold.", placeholder = "")
    private val retryHeads by BooleanSetting("Retry Heads", true, desc = "Clicks an essence head again if it's still there a few seconds later.")
    private val sightline by BooleanSetting("Require Sightline", true, desc = "Ignores secrets hidden behind solid blocks.").withDependency { mode == Mode.NEARBY }
    private val showClick by BooleanSetting("Hand Feedback", true, desc = "Shows your hand swing when it clicks something.")

    private const val RETRY_MS = 3000L
    private const val AIM_TIMEOUT_TICKS = 10
    private val BLACKLISTED_ROOMS = setOf("Water Board", "Three Weirdos")
    // wither essence and redstone key heads
    private val SECRET_HEADS = setOf("2865274b-3097-394e-8149-ec629c72d850", "e0f3e929-869e-3dca-9504-54c666ee6f23", "fed95410-aba1-39df-9b95-1d4f361eb66e")

    private val clicked = HashMap<BlockPos, Long>()
    private var lastClick = 0L
    private var aimed: BlockPos? = null
    private var aimTicks = 0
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
        val from = self.eyePosition
        val to = from.add(self.getViewVector(1f).scale(maxOf(interactReach(), headReach) + 2.0))
        val hit = level.clip(ClipContext(from, to, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, self))
        val pos = hit.blockPos.takeIf { hit.type == HitResult.Type.BLOCK && wanted(level, it) && inReach(level, SilentAim.sentEye(self), it) }?.immutable()
        val now = System.currentTimeMillis()
        if (pos != lookTarget) {
            lookTarget = pos
            lookSince = now
            firedOn = null
        }
        if (pos == null || pos == firedOn || now - lookSince < triggerDelay) return
        if (click(self, pos, hit)) firedOn = pos
    }

    private fun nearbyTick(level: ClientLevel, self: LocalPlayer) {
        val eye = SilentAim.sentEye(self)
        aimed?.let { target ->
            if (!SilentAim.heldBy(this) || ++aimTicks > AIM_TIMEOUT_TICKS || !wanted(level, target) || !inReach(level, eye, target)) return dropAim()
            // only click once the server has the rotation the hit lies along
            val hit = shape(level, target).clip(eye, eye.add(RotationUtils.dir(self.yRotLast, self.xRotLast).scale(reach + 2.0)), target) ?: return
            if (click(self, target, hit)) dropAim()
            return
        }
        if (System.currentTimeMillis() - lastClick < clickDelay) return
        val target = nextTarget(level, self, eye) ?: return
        if (!rotate) {
            val hit = shape(level, target).clip(eye, centre(level, target), target) ?: return
            click(self, target, hit)
            return
        }
        val look = RotationUtils.look(self.eyePosition, centre(level, target))
        if (SilentAim.set(RotationUtils.continuous(self, look[0]), look[1], this, false)) {
            aimed = target
            aimTicks = 0
        }
    }

    private fun nextTarget(level: ClientLevel, self: LocalPlayer, eye: Vec3): BlockPos? {
        val range = ceil(maxOf(interactReach(), headReach)).toInt()
        val origin = BlockPos.containing(eye)
        return BlockPos.betweenClosed(origin.offset(-range, -range, -range), origin.offset(range, range, range))
            .filter { wanted(level, it) && inReach(level, eye, it) && (!sightline || seen(level, self, it)) }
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

    private fun centre(level: ClientLevel, pos: BlockPos): Vec3 = box(level, pos).center

    private fun inReach(level: ClientLevel, eye: Vec3, pos: BlockPos): Boolean {
        val limit = if (level.getBlockState(pos).block is AbstractSkullBlock) headReach else interactReach()
        return eye.distanceTo(RotationUtils.closestPoint(box(level, pos), eye)) <= limit
    }

    private fun seen(level: ClientLevel, self: LocalPlayer, pos: BlockPos): Boolean {
        val hit = level.clip(ClipContext(self.eyePosition, centre(level, pos), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, self))
        return hit.type == HitResult.Type.MISS || hit.blockPos == pos
    }

    private fun click(self: LocalPlayer, target: BlockPos, hit: BlockHitResult): Boolean {
        val wanted = item.trim()
        val slot = if (wanted.isEmpty() || DungeonUtils.inBoss) null
        else (0..8).firstOrNull { self.inventory.getItem(it).hoverName.string.noControlCodes.contains(wanted, true) } ?: return false
        val use = Runnable {
            mc.gameMode?.useItemOn(self, InteractionHand.MAIN_HAND, hit)
            if (showClick) self.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT, false) else self.connection.send(ServerboundPunchPacket.INSTANCE)
        }
        if (slot == null || slot == self.inventory.selectedSlot) use.run()
        else if (!SilentSwap.free() || !SilentSwap.useSlot(slot, "secret aura", use)) return false
        clicked[target] = System.currentTimeMillis()
        lastClick = System.currentTimeMillis()
        self.playSound(SoundEvents.NOTE_BLOCK_PLING.value(), 0.1f, 1f)
        return true
    }

    private fun dropAim() {
        if (aimed != null) SilentAim.release(this)
        aimed = null
        aimTicks = 0
    }
}
