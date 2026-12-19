package com.ashyaddon.features.dungeon

import net.minecraft.world.phys.HitResult
import com.ashyaddon.utils.ClickGuard
import com.ashyaddon.events.TickStartEvent
import com.ashyaddon.events.WorldChangeEvent
import com.ashyaddon.utils.RotationUtils
import com.ashyaddon.utils.SilentAim
import com.odtheking.odin.clickgui.settings.RenderableSetting.Companion.withDependency
import com.odtheking.odin.clickgui.settings.impl.NumberSetting
import com.odtheking.odin.clickgui.settings.impl.SelectorSetting
import com.odtheking.odin.events.RenderExtractEvent
import com.odtheking.odin.events.TickEvent
import com.odtheking.odin.events.core.on
import com.odtheking.odin.events.core.onReceive
import com.odtheking.odin.events.core.onSend
import com.odtheking.odin.features.Category
import com.odtheking.odin.features.Module
import com.odtheking.odin.utils.Color
import com.odtheking.odin.utils.noControlCodes
import com.odtheking.odin.utils.render.BoxStyle
import com.odtheking.odin.utils.render.drawStyledBox
import com.odtheking.odin.utils.skyblock.dungeon.DungeonUtils
import com.odtheking.odin.utils.skyblock.dungeon.terminals.TerminalUtils
import net.minecraft.client.player.LocalPlayer
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket
import net.minecraft.network.protocol.game.ServerboundContainerClosePacket
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.decoration.ArmorStand
import net.minecraft.world.phys.EntityHitResult
import net.minecraft.world.phys.Vec3
import kotlin.math.acos
import kotlin.math.min

object TerminalAura : Module(
    name = "(A) Terminal Aura",
    category = Category.BOSS,
    description = "Opens P3 terminals around you, or the one your crosshair is on."
) {
    private enum class Mode(private val label: String) {
        AURA("Aura"), TRIGGERBOT("Triggerbot");
        override fun toString() = label
    }

    private val mode by SelectorSetting("Mode", Mode.AURA, desc = "Aura opens terminals around you. Triggerbot opens the one your crosshair is on.")
    private val range by NumberSetting("Terminal Click Range", 4.0, 3.0..5.0, 0.1, desc = "How far away a terminal can be opened from, never past your normal reach.")
    private val fov by NumberSetting("FOV", 180.0, 0.0..180.0, 1.0, desc = "How wide a cone in front of you counts.").withDependency { mode == Mode.AURA }
    private val teleportDelay by NumberSetting("Wait After Teleport", 0.0, 0.0..1000.0, 100.0, desc = "How long to hold off after a teleport before clicking again.", unit = "ms")
    private val reopenDelay by NumberSetting("Reopen Delay", 0.0, 0.0..300.0, 10.0, desc = "How long after you close a terminal yourself before one can be opened again.", unit = "ms")

    private const val INACTIVE = "Inactive Terminal"
    private const val INTERACT_COOLDOWN_TICKS = 15
    private const val BOX_SHOW_RANGE = 16.0
    private val BOX = Color(0xC0B4C8FF.toInt())

    @Volatile private var lastTeleport = 0L
    @Volatile private var pending = 0
    private var closedAt = 0L
    private var clickedOnTick = -1

    init {
        onSend<ServerboundContainerClosePacket> {
            if (mc.isSameThread && TerminalUtils.currentTerm != null) closedAt = System.currentTimeMillis()
        }
        onReceive<ClientboundPlayerPositionPacket> { lastTeleport = System.currentTimeMillis() }
        on<TickEvent.Server> { if (pending > 0) pending-- }
        on<WorldChangeEvent> { reset() }

        on<RenderExtractEvent> {
            val self = mc.player ?: return@on
            if (mode != Mode.TRIGGERBOT || !inP3()) return@on
            val eye = SilentAim.sentEye(self)
            val reach = min(range, self.entityInteractionRange())
            for (stand in terminals()) {
                if (stand.distanceToSqr(self) > BOX_SHOW_RANGE * BOX_SHOW_RANGE) continue
                val box = pickBox(stand)
                val inReach = RotationUtils.closestPoint(box, eye).distanceTo(eye) <= reach
                drawStyledBox(box, BOX, if (inReach) BoxStyle.FILLED_OUTLINE else BoxStyle.OUTLINE, false)
            }
        }

        on<TickStartEvent> {
            val self = mc.player ?: return@on
            // the aim stays through the movement packet that follows the click
            if (clickedOnTick != self.tickCount && (pending > 0 || !mayClick())) dropAim()
            if (TerminalUtils.currentTerm != null) return@on run { pending = 0 }
            if (pending > 0 || !mayClick()) return@on
            val reach = min(range, self.entityInteractionRange())
            if (mode == Mode.TRIGGERBOT) {
                dropAim()
                val hit = (mc.hitResult as? EntityHitResult)?.takeIf { isTerminal(it.entity) } ?: return@on
                if (hit.location.distanceTo(SilentAim.sentEye(self)) > reach || !ClickGuard.settled()) return@on
                if (ClickGuard.useOn(hit)) pending = INTERACT_COOLDOWN_TICKS
                return@on
            }
            val eye = self.eyePosition
            val target = terminals().firstOrNull { angleTo(self, it) <= fov && reachable(self, eye, it, reach) } ?: return@on dropAim()
            val at = if (SilentAim.heldBy(this@TerminalAura)) RotationUtils.sentHit(self, pickBox(target), reach) else null
            val look = RotationUtils.look(eye, RotationUtils.aimPoint(eye, pickBox(target), reach))
            if (!SilentAim.set(RotationUtils.continuous(self, look[0]), look[1], this@TerminalAura)) return@on
            if (at == null || !ClickGuard.useOn(EntityHitResult(target, at))) return@on
            clickedOnTick = self.tickCount
            pending = INTERACT_COOLDOWN_TICKS
        }
    }

    private fun mayClick(): Boolean {
        val self = mc.player ?: return false
        val now = System.currentTimeMillis()
        return mc.level != null && inP3() && now - lastTeleport >= teleportDelay && now - closedAt >= reopenDelay &&
            TerminalUtils.currentTerm == null && !self.hasContainerOpen() && mc.gui.screen() == null
    }

    private fun dropAim() {
        SilentAim.release(this)
        clickedOnTick = -1
    }

    override fun onDisable() {
        dropAim()
        super.onDisable()
    }

    override fun onEnable() {
        reset()
        super.onEnable()
    }

    private fun reset() {
        lastTeleport = 0
        pending = 0
        closedAt = 0
    }

    private fun inP3() = DungeonUtils.inBoss && DungeonUtils.isFloor(7)

    private fun isTerminal(entity: Entity) = entity is ArmorStand && entity.displayName.string.noControlCodes == INACTIVE

    private fun terminals() = mc.level?.entitiesForRendering()?.filterIsInstance<ArmorStand>()?.filter { isTerminal(it) } ?: emptyList()

    private fun pickBox(entity: Entity) = entity.boundingBox.inflate(entity.pickRadius.toDouble())

    private fun reachable(self: LocalPlayer, eye: Vec3, entity: Entity, reach: Double): Boolean {
        val box = pickBox(entity)
        if (RotationUtils.closestPoint(box, eye).distanceTo(eye) > reach) return false
        val aim = RotationUtils.aimPoint(eye, box, reach)
        val face = if (box.contains(eye)) eye else box.clip(eye, aim).orElse(aim)
        return RotationUtils.clip(self, eye, face).type == HitResult.Type.MISS
    }

    private fun angleTo(self: LocalPlayer, entity: Entity): Double {
        val dot = self.lookAngle.normalize().dot(entity.position().subtract(self.eyePosition).normalize()).coerceIn(-1.0, 1.0)
        return Math.toDegrees(acos(dot))
    }
}
