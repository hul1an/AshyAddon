package com.ashyaddon.features.movement

import com.ashyaddon.Categories
import com.ashyaddon.events.MotionEvent
import com.ashyaddon.events.MoveInputEvent
import com.ashyaddon.events.TickStartEvent
import com.ashyaddon.events.WorldChangeEvent
import com.ashyaddon.utils.KeyState
import com.ashyaddon.utils.MoveFix
import com.ashyaddon.utils.RotationUtils
import com.odtheking.odin.clickgui.settings.RenderableSetting.Companion.withDependency
import com.odtheking.odin.clickgui.settings.impl.BooleanSetting
import com.odtheking.odin.clickgui.settings.impl.NumberSetting
import com.odtheking.odin.events.core.on
import com.odtheking.odin.events.core.onReceive
import com.odtheking.odin.features.Module
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket
import net.minecraft.world.entity.player.Input
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * Menus release every key, so the keys held when the menu opened are kept ("latched") and replayed.
 * Steer turns you so the latched keys walk where the keys you hold now point.
 */
object InventoryWalk : Module(
    name = "(A) Inventory Walk",
    category = Categories.MOVEMENT,
    description = "Allows you to move while inside an inventory. Moving with a menu open is a ban risk."
) {
    private val jolt by BooleanSetting("Jolt", false, desc = "Keeps the menu open longer by making the server correct your position over and over, which is easy to spot. Off, it shuts after about half a second.")
    private val joltStrength by NumberSetting("Jolt Strength", 0.2, 0.02..1.0, 0.01, desc = "How strong Jolt is. Higher keeps the menu open longer.").withDependency { jolt }
    private val steer by BooleanSetting("Steer", true, desc = "Lets the movement keys change direction while the menu is open. Off, you carry on the way you were already going.")

    private var latched: Input? = null
    private var lastFree: Input = Input.EMPTY
    @Volatile
    private var correctionLanded = false
    private var chainStarted = false
    private var wasOpen = false
    private var baseYaw = 0f

    private fun inContainer(): Boolean {
        val screen = mc.gui.screen()
        return screen is AbstractContainerScreen<*> && screen.focused !is EditBox
    }

    init {
        on<MoveInputEvent> {
            if (!inContainer()) {
                latched = null
                lastFree = input.keyPresses
                return@on
            }
            input.keyPresses = latched ?: lastFree.also { latched = it }
        }

        on<MotionEvent.Pre> {
            if (!inContainer()) return@on
            val player = mc.player ?: return@on
            if (latched?.sprint() == true && !player.isSprinting) player.isSprinting = true
            if (!jolt || (chainStarted && !correctionLanded)) return@on
            correctionLanded = false
            chainStarted = true
            val yaw = Math.toRadians(player.yRot.toDouble())
            player.setPos(player.x + sin(yaw) * joltStrength, player.y, player.z - cos(yaw) * joltStrength)
        }

        onReceive<ClientboundPlayerPositionPacket> { correctionLanded = true }

        on<TickStartEvent> {
            val open = inContainer()
            val player = mc.player
            if (open && !wasOpen) {
                chainStarted = false
                correctionLanded = false
                baseYaw = player?.yRot ?: 0f
            } else if (!open && wasOpen) {
                latched = null
                chainStarted = false
            }
            wasOpen = open
            if (!open || player == null || !steer) return@on
            val want = steerYaw()
            if (want.isNaN()) return@on
            RotationUtils.faceYaw(player, want)
            player.yHeadRot = player.yRot
        }

        on<WorldChangeEvent> {
            latched = null
            chainStarted = false
            correctionLanded = false
            wasOpen = false
        }
    }

    private fun steerYaw(): Float {
        val held = latched ?: return Float.NaN
        val options = mc.options
        val wantForward = MoveFix.impulse(KeyState.physicallyDown(mc, options.keyUp), KeyState.physicallyDown(mc, options.keyDown))
        val wantLeft = MoveFix.impulse(KeyState.physicallyDown(mc, options.keyLeft), KeyState.physicallyDown(mc, options.keyRight))
        if (wantForward == 0f && wantLeft == 0f) return Float.NaN
        val haveForward = MoveFix.impulse(held.forward(), held.backward())
        val haveLeft = MoveFix.impulse(held.left(), held.right())
        if (haveForward == 0f && haveLeft == 0f) return Float.NaN
        return baseYaw - Math.toDegrees(atan2(wantLeft, wantForward).toDouble()).toFloat() + Math.toDegrees(atan2(haveLeft, haveForward).toDouble()).toFloat()
    }

    override fun onDisable() {
        super.onDisable()
        latched = null
        chainStarted = false
        correctionLanded = false
        wasOpen = false
    }
}
