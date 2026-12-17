package com.ashyaddon.features.rift

import com.ashyaddon.Categories
import com.ashyaddon.events.TickStartEvent
import com.ashyaddon.utils.RotationUtils
import com.ashyaddon.utils.SilentAim
import com.ashyaddon.utils.SlayerBoss
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Module
import com.odtheking.odin.utils.skyblock.Island
import com.odtheking.odin.utils.skyblock.LocationUtils
import net.minecraft.client.player.LocalPlayer
import net.minecraft.world.entity.Entity
import kotlin.math.roundToInt

object AntiShy : Module(
    name = "(A) Anti Shy",
    category = Categories.RIFT,
    description = "Turns you away from a Shy while it is hiding its face, then turns you back."
) {
    private val LINES = setOf("Don't look at me!", "Look away!", "Eek!", "I'm ugly! :(")
    private const val RANGE = 8.0
    private const val MAX_PITCH = 45f
    private var holding = false

    init {
        on<TickStartEvent> {
            val player = mc.player ?: return@on letGo(null)
            val line = nearestLine(player) ?: return@on letGo(player)
            val away = RotationUtils.look(player.eyePosition, line.position())[0] + 180f
            val wireYaw = player.yRotLast
            val wirePitch = player.xRotLast
            var yawStep = RotationUtils.wrapDegrees(away - wireYaw)
            var pitchStep = player.xRot.coerceIn(-MAX_PITCH, MAX_PITCH) - wirePitch
            val gcd = RotationUtils.gcd()
            if (gcd > 0f) {
                yawStep = (yawStep / gcd).roundToInt() * gcd
                pitchStep = (pitchStep / gcd).roundToInt() * gcd
            }
            holding = SilentAim.set(wireYaw + yawStep, (wirePitch + pitchStep).coerceIn(-90f, 90f), this, true)
        }
    }

    override fun onDisable() {
        letGo(mc.player)
        super.onDisable()
    }

    private fun nearestLine(player: LocalPlayer): Entity? {
        if (!LocationUtils.isCurrentArea(Island.Rift)) return null
        return mc.level?.getEntities(player, player.boundingBox.inflate(RANGE))
            ?.filter { it.distanceToSqr(player) <= RANGE * RANGE && SlayerBoss.nametagText(it) in LINES }
            ?.minByOrNull { it.distanceToSqr(player) }
    }

    private fun letGo(player: LocalPlayer?) {
        if (!holding) return
        holding = false
        SilentAim.release(this)
        if (player == null) return
        // keep the camera yaw continuous with what the server last saw
        val shift = RotationUtils.continuous(player, player.yRot) - player.yRot
        if (shift != 0f) {
            player.yRot += shift
            player.yRotO += shift
        }
    }
}
