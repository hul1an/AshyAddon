package com.ashyaddon.features.render

import com.ashyaddon.events.MoveInputEvent
import com.ashyaddon.utils.Freecam
import com.odtheking.odin.clickgui.settings.impl.NumberSetting
import com.odtheking.odin.events.TickEvent
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Category
import com.odtheking.odin.features.Module
import net.minecraft.world.entity.player.Input
import net.minecraft.world.phys.Vec2
import kotlin.math.floor

object FreecamModule : Module(
    name = "(A) Freecam",
    category = Category.RENDER,
    description = "Detaches the camera from the player client side so you can fly it through walls."
) {
    private val horizontal by NumberSetting("Horizontal Speed", 12.0, 1.0..60.0, 1.0, desc = "How fast the camera moves across the ground.", unit = "b/s")
    private val vertical by NumberSetting("Vertical Speed", 8.0, 1.0..60.0, 1.0, desc = "How fast the camera rises and falls.", unit = "b/s")

    private val coords by TextHUD("Freecam Coords", "Where the camera is while you fly it.", example = { "XYZ 0.000, 64.000, 0.000" }) {
        val player = mc.player
        if (!Freecam.active || player == null) null
        else {
            val y = Freecam.y - player.eyeHeight
            "XYZ %.3f, %.3f, %.3f §7(%d, %d, %d)".format(Freecam.x, y, Freecam.z, floor(Freecam.x).toInt(), floor(y).toInt(), floor(Freecam.z).toInt())
        }
    }

    init {
        on<TickEvent.End> {
            if (mc.player == null) return@on toggle()
            Freecam.setSpeed(horizontal, vertical)
        }

        // the keys fly the camera, so the body stands still
        on<MoveInputEvent> {
            input.keyPresses = Input.EMPTY
            input.moveVector = Vec2.ZERO
        }
    }

    override fun onEnable() {
        super.onEnable()
        val player = mc.player ?: return toggle()
        Freecam.setSpeed(horizontal, vertical)
        Freecam.start(player)
    }

    override fun onDisable() {
        super.onDisable()
        Freecam.stop()
    }
}
