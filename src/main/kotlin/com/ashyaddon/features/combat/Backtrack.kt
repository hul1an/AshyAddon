package com.ashyaddon.features.combat

import com.ashyaddon.utils.RotationUtils
import com.ashyaddon.Categories
import com.ashyaddon.events.TickStartEvent
import com.ashyaddon.events.WorldChangeEvent
import com.ashyaddon.features.misc.AntiBot
import com.ashyaddon.mixin.ClientboundMoveEntityPacketAccessor
import com.odtheking.odin.clickgui.settings.RenderableSetting.Companion.withDependency
import com.odtheking.odin.clickgui.settings.impl.BooleanSetting
import com.odtheking.odin.clickgui.settings.impl.ColorSetting
import com.odtheking.odin.clickgui.settings.impl.NumberSetting
import com.odtheking.odin.events.PacketEvent
import com.odtheking.odin.events.RenderExtractEvent
import com.odtheking.odin.events.core.on
import com.odtheking.odin.events.core.onReceive
import com.odtheking.odin.features.Module
import com.odtheking.odin.utils.Color
import com.odtheking.odin.utils.render.BoxStyle
import com.odtheking.odin.utils.render.drawStyledBox
import net.minecraft.client.player.LocalPlayer
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.game.ClientGamePacketListener
import net.minecraft.network.protocol.game.ClientboundEntityPositionSyncPacket
import net.minecraft.network.protocol.game.ClientboundMoveEntityPacket
import net.minecraft.network.protocol.game.ClientboundTeleportEntityPacket
import net.minecraft.network.protocol.game.VecDeltaCodec
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.PositionMoveRotation
import net.minecraft.world.entity.player.Player
import net.minecraft.world.phys.EntityHitResult
import net.minecraft.world.phys.Vec3
import java.util.ArrayDeque

/** Holds back only the target's own movement packets, so the server sees nothing different from a normal client. */
object Backtrack : Module(
    name = "(A) Backtrack",
    category = Categories.COMBAT,
    description = "Shows the player you're fighting slightly in the past."
) {
    private val delay by NumberSetting("Delay", 150, 0..400, 10, desc = "How far in the past the player you're fighting is shown.", unit = "ms")
    private val whileFighting by BooleanSetting("Only While Fighting", true, desc = "Only lags them while you're holding the attack key.")
    private val range by NumberSetting("Range", 6.0, 1.0..12.0, 0.5, desc = "How close they have to be before they're lagged.", unit = "m")
    private val visuals by BooleanSetting("Visuals", true, desc = "Boxes where they really are.")
    private val color by ColorSetting("Color", Color(0xFF60C8FF.toInt()), true, desc = "The real position box.").withDependency { visuals }

    private const val MAX_HELD = 64

    private class Held(val packet: Packet<ClientGamePacketListener>, val dueMs: Long)

    private val queue = ArrayDeque<Held>()
    @Volatile private var targetId = -1
    @Volatile private var delayMs = 0L

    init {
        onReceive<Packet<*>> {
            val target = targetId
            if (target < 0 || !moves(this) || entityOf(this) != target) return@onReceive
            @Suppress("UNCHECKED_CAST")
            val overflowed = synchronized(queue) {
                queue.addLast(Held(this as Packet<ClientGamePacketListener>, System.currentTimeMillis() + delayMs))
                queue.size > MAX_HELD
            }
            it.cancel()
            if (overflowed) mc.execute { flush() }
        }

        on<TickStartEvent> {
            deliver(System.currentTimeMillis())
            val self = mc.player
            val target = if (self == null || mc.gui.screen() != null) null else target(self)
            if (self == null || target == null || !worthHolding(self, target)) disarm() else arm(target.id, delay.toLong())
        }

        on<WorldChangeEvent> {
            synchronized(queue) { queue.clear() }
            targetId = -1
        }

        on<RenderExtractEvent> {
            if (!visuals || targetId < 0 || synchronized(queue) { queue.isEmpty() }) return@on
            val target = mc.level?.getEntity(targetId) ?: return@on
            val real = realPosition(target)
            if (real.distanceToSqr(target.position()) <= 0.04) return@on
            drawStyledBox(target.boundingBox.move(real.subtract(target.position())), color, BoxStyle.OUTLINE, false)
        }
    }

    override fun onDisable() {
        disarm()
        super.onDisable()
    }

    private fun arm(entityId: Int, wanted: Long) {
        if (targetId != entityId) {
            flush()
            targetId = entityId
        }
        delayMs = wanted.coerceIn(0L, 400L)
    }

    private fun disarm() {
        targetId = -1
        flush()
    }

    private fun target(self: LocalPlayer): Player? {
        if (whileFighting && !mc.options.keyAttack.isDown) return null
        val looked = (mc.hitResult as? EntityHitResult)?.entity as? Player ?: return null
        return looked.takeIf { it !== self && AntiBot.isEnemy(it) && self.distanceTo(it) <= range }
    }

    // only while the shown body is closer than the real one, and never once the real one is out of reach
    private fun worthHolding(self: LocalPlayer, target: Player): Boolean {
        val eye = self.eyePosition
        val real = realPosition(target)
        val box = target.boundingBox.move(real.subtract(target.position()))
        if (RotationUtils.closestPoint(box, eye).distanceTo(eye) > self.entityInteractionRange()) return false
        return eye.distanceToSqr(real) >= eye.distanceToSqr(target.position())
    }

    private fun realPosition(entity: Entity): Vec3 {
        val queued = synchronized(queue) { queue.map { it.packet } }
        if (queued.isEmpty()) return entity.position()
        val codec = VecDeltaCodec()
        codec.setBase(entity.positionCodec.base)
        var at = entity.position()
        for (packet in queued) {
            at = when (packet) {
                is ClientboundMoveEntityPacket -> if (packet.hasPosition()) packet.positionDelta.decode(codec).endPosition() else at
                is ClientboundEntityPositionSyncPacket -> packet.position().endPosition()
                is ClientboundTeleportEntityPacket ->
                    PositionMoveRotation.calculateAbsolute(PositionMoveRotation(at, Vec3.ZERO, 0f, 0f), packet.change(), packet.relatives()).position()
                else -> at
            }
            codec.setBase(at)
        }
        return at
    }

    private fun moves(packet: Packet<*>) =
        packet is ClientboundMoveEntityPacket || packet is ClientboundEntityPositionSyncPacket || packet is ClientboundTeleportEntityPacket

    private fun entityOf(packet: Packet<*>): Int = when (packet) {
        is ClientboundMoveEntityPacket -> (packet as ClientboundMoveEntityPacketAccessor).`ashy$entityId`()
        is ClientboundEntityPositionSyncPacket -> packet.id()
        is ClientboundTeleportEntityPacket -> packet.id()
        else -> -1
    }

    private fun deliver(now: Long) {
        val due = synchronized(queue) {
            buildList { while (queue.isNotEmpty() && queue.peekFirst().dueMs <= now) add(queue.removeFirst().packet) }
        }
        handle(due)
    }

    private fun flush() {
        val all = synchronized(queue) { queue.map { it.packet }.also { queue.clear() } }
        if (all.isEmpty()) return
        if (mc.isSameThread) handle(all) else mc.execute { handle(all) }
    }

    private fun handle(packets: List<Packet<ClientGamePacketListener>>) {
        val listener = mc.connection ?: return
        for (packet in packets) packet.handle(listener)
    }
}
