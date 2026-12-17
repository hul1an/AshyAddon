package com.ashyaddon.features.dungeon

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
import net.minecraft.world.InteractionHand
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.decoration.ArmorStand
import net.minecraft.world.level.ClipContext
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
    private val range by NumberSetting("Terminal Click Range", 4.0, 3.0..5.0, 0.1, desc = "How far away a terminal can be opened from. Nothing past 4 blocks is opened.")
    private val fov by NumberSetting("FOV", 180.0, 0.0..180.0, 1.0, desc = "How wide a cone in front of you counts.").withDependency { mode == Mode.AURA }
    private val teleportDelay by NumberSetting("Wait After Teleport", 0.0, 0.0..1000.0, 100.0, desc = "How long to hold off after a teleport before clicking again.", unit = "ms")
    private val reopenDelay by NumberSetting("Reopen Delay", 0.0, 0.0..300.0, 10.0, desc = "How long after you close a terminal yourself before one can be opened again.", unit = "ms")

    private const val INACTIVE = "Inactive Terminal"
    // the server refuses terminal opens past this, whatever your reach
    private const val HARD_REACH = 4.0
    private const val INTERACT_COOLDOWN_TICKS = 15
    private const val BOX_SHOW_RANGE = 16.0
    private val BOX = Color(0xC0B4C8FF.toInt())

    @Volatile private var lastTeleport = 0L
    @Volatile private var pending = 0
    private var closedAt = 0L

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
                val box = stand.boundingBox.inflate(stand.pickRadius.toDouble())
                val inReach = RotationUtils.closestPoint(box, eye).distanceTo(eye) <= reach
                drawStyledBox(box, BOX, if (inReach) BoxStyle.FILLED_OUTLINE else BoxStyle.OUTLINE, false)
            }
        }

        on<TickStartEvent> {
            val self = mc.player ?: return@on
            val gameMode = mc.gameMode ?: return@on
            if (mc.level == null || !inP3()) return@on
            if (System.currentTimeMillis() - lastTeleport < teleportDelay) return@on
            if (TerminalUtils.currentTerm != null) return@on run { pending = 0 }
            if (pending > 0 || self.hasContainerOpen() || mc.gui.screen() != null) return@on
            if (System.currentTimeMillis() - closedAt < reopenDelay) return@on
            val eye = SilentAim.sentEye(self)
            if (mode == Mode.TRIGGERBOT) {
                val hit = crosshairTerminal(self, eye) ?: return@on
                gameMode.interact(self, hit.entity, hit, InteractionHand.MAIN_HAND)
                pending = INTERACT_COOLDOWN_TICKS
                return@on
            }
            val target = terminals().firstOrNull { distanceTo(it, eye) < min(range, HARD_REACH) && angleTo(self, it) <= fov } ?: return@on
            val box = target.boundingBox
            val at = box.clip(self.eyePosition, box.center).orElse(null) ?: return@on
            gameMode.interact(self, target, EntityHitResult(target, at), InteractionHand.MAIN_HAND)
            pending = INTERACT_COOLDOWN_TICKS
        }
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

    private fun terminals() = mc.level?.entitiesForRendering()?.filterIsInstance<ArmorStand>()?.filter { it.displayName.string.noControlCodes == INACTIVE } ?: emptyList()

    private fun crosshairTerminal(self: LocalPlayer, eye: Vec3): EntityHitResult? {
        val level = mc.level ?: return null
        val reach = min(range, self.entityInteractionRange())
        val from = self.eyePosition
        val to = from.add(self.getViewVector(1f).scale(reach + 2.0))
        val blocked = level.clip(ClipContext(from, to, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, self)).location.distanceToSqr(from)
        var best: EntityHitResult? = null
        var bestDistance = Double.MAX_VALUE
        for (stand in terminals()) {
            val box = stand.boundingBox.inflate(stand.pickRadius.toDouble())
            val at = if (box.contains(from)) from else box.clip(from, to).orElse(null) ?: continue
            if (at.distanceTo(eye) > reach) continue
            val distance = at.distanceToSqr(from)
            if (distance <= blocked && distance < bestDistance) {
                best = EntityHitResult(stand, at)
                bestDistance = distance
            }
        }
        return best
    }

    private fun distanceTo(entity: Entity, eye: Vec3): Double {
        val box = entity.boundingBox.inflate(entity.bbWidth.toDouble())
        return if (box.contains(eye)) 0.0 else RotationUtils.closestPoint(box, eye).distanceTo(eye)
    }

    private fun angleTo(self: LocalPlayer, entity: Entity): Double {
        val dot = self.lookAngle.normalize().dot(entity.position().subtract(self.eyePosition).normalize()).coerceIn(-1.0, 1.0)
        return Math.toDegrees(acos(dot))
    }
}
