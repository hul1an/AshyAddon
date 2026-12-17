package com.ashyaddon.features.ravenguard

import com.ashyaddon.Categories
import com.ashyaddon.utils.Places
import com.ashyaddon.utils.ashyMessage
import com.odtheking.odin.clickgui.settings.RenderableSetting.Companion.withDependency
import com.odtheking.odin.clickgui.settings.impl.BooleanSetting
import com.odtheking.odin.clickgui.settings.impl.NumberSetting
import com.odtheking.odin.events.TickEvent
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Module
import net.minecraft.client.resources.sounds.SimpleSoundInstance
import net.minecraft.sounds.SoundEvents
import net.minecraft.world.entity.player.Player
import java.util.UUID
import kotlin.math.cos
import kotlin.math.sqrt

object Alerts : Module(
    name = "(A) Alerts",
    category = Categories.RAVENGUARD,
    description = "Tells you when someone's aiming at you or camping mid."
) {
    private val threat by BooleanSetting("Threat", true, desc = "Warns you when someone is aiming at you.")
    private val range by NumberSetting("Range", 24.0, 6.0..60.0, 1.0, desc = "How close they have to be to count.", unit = "m").withDependency { threat }
    private val angle by NumberSetting("Aim Cone", 30.0, 5.0..90.0, 1.0, desc = "How directly they have to be facing you.", unit = "°").withDependency { threat }
    private val proximity by BooleanSetting("Proximity Only", false, desc = "Warns about anyone close by, aiming at you or not.").withDependency { threat }
    private val mid by BooleanSetting("Mid Camper", true, desc = "Warns when someone is camping the middle of the map.")
    private val radius by NumberSetting("Radius", 16.0, 4.0..64.0, 1.0, desc = "How big the middle area is.", unit = "m").withDependency { mid }
    private val centreX by NumberSetting("Centre X", 1.0, -1000.0..1000.0, 1.0, desc = "The middle's X coordinate.").withDependency { mid }
    private val centreY by NumberSetting("Centre Y", 67.0, 0.0..320.0, 1.0, desc = "The middle's Y coordinate.").withDependency { mid }
    private val centreZ by NumberSetting("Centre Z", 1.0, -1000.0..1000.0, 1.0, desc = "The middle's Z coordinate.").withDependency { mid }
    private val ignoreHeight by BooleanSetting("Ignore Height", true, desc = "Counts anyone inside the circle, at any height.").withDependency { mid }
    private val sound by BooleanSetting("Sound", true, desc = "Plays a sound with the warning.")
    private val cooldown by NumberSetting("Cooldown", 5.0, 1.0..60.0, 1.0, desc = "How long before the same warning can fire again.", unit = "s")

    private val lastThreat = HashMap<UUID, Long>()
    private val lastMid = HashMap<UUID, Long>()

    init {
        on<TickEvent.End> {
            val self = mc.player ?: return@on
            val level = mc.level ?: return@on
            if (mc.gui.screen() != null || Places.inTown() || (!threat && !mid)) return@on
            val now = System.currentTimeMillis()
            val gap = (cooldown * 1000).toLong()
            val eye = self.eyePosition
            val cosCone = cos(Math.toRadians(angle))
            for (player in level.players()) {
                if (player === self || player.isCurrentlyGlowing || !player.isAlive) continue
                if (threat) {
                    val distance = self.distanceTo(player)
                    val near = distance <= range
                    val aiming = near && !proximity && player.getViewVector(1f).dot(eye.subtract(player.eyePosition).normalize()) > cosCone
                    if (near && (proximity || aiming) && due(lastThreat, player, now, gap)) {
                        warn("§cThreat: §f${player.name.string} §7${distance.toInt()}m ${if (proximity) "nearby" else "aiming at you"}")
                    }
                }
                if (mid) {
                    val dx = player.x - centreX
                    val dy = player.y - centreY
                    val dz = player.z - centreZ
                    val distance = if (ignoreHeight) sqrt(dx * dx + dz * dz) else sqrt(dx * dx + dy * dy + dz * dz)
                    if (distance <= radius && due(lastMid, player, now, gap)) warn("§eMid camper: §f${player.name.string} §7${distance.toInt()}m from mid")
                }
            }
            lastThreat.entries.removeIf { now - it.value > 60_000 }
            lastMid.entries.removeIf { now - it.value > 60_000 }
        }
    }

    override fun onDisable() {
        lastThreat.clear()
        lastMid.clear()
        super.onDisable()
    }

    private fun due(last: MutableMap<UUID, Long>, player: Player, now: Long, gap: Long): Boolean {
        val at = last[player.uuid]
        if (at != null && now - at < gap) return false
        last[player.uuid] = now
        return true
    }

    private fun warn(text: String) {
        ashyMessage(text)
        if (sound) mc.soundManager.play(SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_PLING, 1.5f))
    }
}
