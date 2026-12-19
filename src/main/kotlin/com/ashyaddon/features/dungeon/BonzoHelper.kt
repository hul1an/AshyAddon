package com.ashyaddon.features.dungeon

import com.ashyaddon.events.MoveInputEvent
import com.ashyaddon.events.TickStartEvent
import com.ashyaddon.events.WorldChangeEvent
import com.ashyaddon.utils.ItemTags
import com.odtheking.odin.clickgui.settings.impl.NumberSetting
import com.odtheking.odin.events.core.on
import com.odtheking.odin.events.core.onReceive
import com.odtheking.odin.events.core.onSend
import com.odtheking.odin.features.Category
import com.odtheking.odin.features.Module
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket
import net.minecraft.network.protocol.game.ServerboundUseItemPacket
import net.minecraft.world.InteractionHand
import net.minecraft.world.entity.player.Input
import net.minecraft.world.item.ItemStack
import net.minecraft.world.phys.Vec3
import kotlin.math.roundToInt

/** Freezes you after a Bonzo's Staff shot until its knockback lands, so the launch always goes the same way. */
object BonzoHelper : Module(
    name = "(A) Bonzo Helper",
    category = Category.DUNGEON,
    description = "Freezes you after using the Bonzo's Staff so the launch is consistent. Hanging in the air is a ban risk."
) {
    private val delay by NumberSetting("Freeze Delay", 0, 0..5, 1, desc = "Ticks you keep moving after the shot before you freeze. 0 freezes right away.", unit = "t")
    private val timeout by NumberSetting("Launch Timeout", 1500.0, 100.0..1500.0, 50.0, desc = "How long you're held in place waiting for the launch.", unit = "ms")

    private var holding = false
    private var pending = 0
    @Volatile private var velocities = 0
    private var seen = 0
    private var held = 0

    init {
        onSend<ServerboundUseItemPacket> {
            if (hand != InteractionHand.MAIN_HAND || !mc.isSameThread || holding || pending > 0) return@onSend
            val self = mc.player ?: return@onSend
            if (!isStaff(self.mainHandItem)) return@onSend
            seen = velocities
            if (delay > 0) pending = delay else freeze()
        }
        onReceive<ClientboundSetEntityMotionPacket> {
            if (id() == mc.player?.id) velocities++
        }
        on<TickStartEvent> {
            when {
                pending > 0 -> if (velocities != seen) pending = 0 else if (--pending == 0) freeze()
                holding -> if (velocities != seen || ++held > (timeout / 50).roundToInt()) letGo() else mc.player?.deltaMovement = Vec3.ZERO
            }
        }
        on<MoveInputEvent> {
            if (holding) input.keyPresses = Input(false, false, false, false, false, input.keyPresses.shift(), false)
        }
        on<WorldChangeEvent> {
            holding = false
            pending = 0
        }
    }

    override fun onDisable() {
        letGo()
        super.onDisable()
    }

    private fun freeze() {
        holding = true
        held = 0
        mc.player?.deltaMovement = Vec3.ZERO
    }

    private fun letGo() {
        pending = 0
        holding = false
    }

    private fun isStaff(stack: ItemStack) =
        !stack.isEmpty && ("BONZO_STAFF" in ItemTags.skyblockId(stack).uppercase() || "bonzo's staff" in stack.hoverName.string.lowercase())
}
