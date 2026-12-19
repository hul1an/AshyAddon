package com.ashyaddon.features.movement

import com.ashyaddon.Categories
import com.ashyaddon.events.MoveInputEvent
import com.ashyaddon.events.TickStartEvent
import com.odtheking.odin.events.core.on
import com.odtheking.odin.events.core.onReceive
import com.odtheking.odin.events.core.onSend
import com.odtheking.odin.features.Module
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket
import net.minecraft.network.protocol.game.ServerboundUseItemPacket
import net.minecraft.world.entity.player.Input
import net.minecraft.world.phys.Vec3

/**
 * Stops sending position packets while held, so the server keeps you where you froze, and gives back
 * the knockback you had on release. Teleport items release it, since the server moves you anyway.
 */
object Stasis : Module(
    name = "(A) Stasis",
    category = Categories.MOVEMENT,
    description = "Freezes you in place and holds previous knockback until released. Hanging in the air is a ban risk."
) {
    private var held = false
    private var saved: Vec3 = Vec3.ZERO
    private var heldRecord: Vec3? = null
    private var serverMovedUs = false

    private val TELEPORTS = listOf("Aspect of the", "Ender Pearl", "Etherwarp", "Wither Blade", "Hyperion", "Astraea", "Scylla", "Valkyrie")

    init {
        on<TickStartEvent> {
            if (held) mc.player?.deltaMovement = Vec3.ZERO
        }

        on<MoveInputEvent> {
            if (held) input.keyPresses = Input(false, false, false, false, false, input.keyPresses.shift(), false)
        }

        onSend<ServerboundUseItemPacket> {
            val self = mc.player ?: return@onSend
            val name = self.mainHandItem.hoverName.string
            if (held && mc.isSameThread && TELEPORTS.any { it in name }) {
                saved = Vec3.ZERO
                toggle()
            }
        }

        onSend<ServerboundMovePlayerPacket> { event ->
            val self = mc.player ?: return@onSend
            if (!held || self.hurtTime != 0 || serverMovedUs || this is ServerboundMovePlayerPacket.Rot) return@onSend
            event.cancel()
            heldRecord?.let {
                self.xLast = it.x
                self.yLast = it.y
                self.zLast = it.z
            }
            if (this is ServerboundMovePlayerPacket.PosRot) {
                mc.connection?.send(ServerboundMovePlayerPacket.Rot(getYRot(self.yRot), getXRot(self.xRot), isOnGround, horizontalCollision()))
            }
        }

        onReceive<ClientboundPlayerPositionPacket> {
            if (held) serverMovedUs = true
        }
    }

    override fun onEnable() {
        super.onEnable()
        val self = mc.player ?: return
        serverMovedUs = false
        held = true
        saved = self.deltaMovement
        self.isSprinting = false
        heldRecord = Vec3(self.xLast, self.yLast, self.zLast)
    }

    override fun onDisable() {
        super.onDisable()
        if (!held) return
        held = false
        heldRecord = null
        mc.player?.let {
            it.deltaMovement = saved
            it.isSprinting = false
        }
    }
}
