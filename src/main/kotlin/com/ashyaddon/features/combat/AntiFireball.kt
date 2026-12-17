package com.ashyaddon.features.combat

import com.ashyaddon.Categories
import com.ashyaddon.events.TickStartEvent
import com.ashyaddon.utils.RotationUtils
import com.ashyaddon.utils.SilentAim
import com.odtheking.odin.clickgui.settings.impl.BooleanSetting
import com.odtheking.odin.clickgui.settings.impl.NumberSetting
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Module
import net.minecraft.client.player.LocalPlayer
import net.minecraft.world.InteractionHand
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.projectile.hurtingprojectile.AbstractHurtingProjectile
import net.minecraft.world.entity.projectile.hurtingprojectile.DragonFireball
import net.minecraft.world.entity.projectile.hurtingprojectile.LargeFireball
import net.minecraft.world.entity.projectile.hurtingprojectile.SmallFireball
import net.minecraft.world.item.component.SwingAnimation
import net.minecraft.world.phys.Vec3

/** Aims silently one tick, then hits the fireball on the next once the server has that rotation. */
object AntiFireball : Module(
    name = "(A) Anti Fireball",
    category = Categories.COMBAT,
    description = "Hits incoming fireballs back the way they came."
) {
    private val range by NumberSetting("Range", 3.0, 1.0..3.0, 0.1, desc = "How close a fireball has to get before it gets hit.", unit = "m")
    private val delay by NumberSetting("Delay", 100, 0..500, 10, desc = "The shortest gap between two hits, so a volley isn't swatted all at once.", unit = "ms")
    private val onlyClosing by BooleanSetting("Only Incoming", true, desc = "Only hits fireballs that are coming at you, and leaves ones already going past.")
    private val blaze by BooleanSetting("Blaze", true, desc = "The small fireballs blazes shoot.")
    private val charge by BooleanSetting("Fire Charge", true, desc = "The big exploding ones, thrown by players and shot by ghasts.")
    private val dragon by BooleanSetting("Dragon", true, desc = "The dragon's purple fireballs.")

    // survival attack reach
    private const val HARD_REACH = 3.0
    private const val REACH_SAFETY = 0.1
    private const val FRESH_TICKS = 2

    private var aimedId = -1
    private var nextSwat = 0L

    init {
        on<TickStartEvent> {
            val player = mc.player
            val level = mc.level
            val gameMode = mc.gameMode
            if (player == null || level == null || gameMode == null || mc.connection == null || mc.gui.screen() != null ||
                player.isUsingItem || gameMode.isDestroying) return@on stand()
            val sentEye = SilentAim.sentEye(player)
            val now = System.currentTimeMillis()
            val aimed = if (aimedId < 0) null else level.getEntity(aimedId)
            aimedId = -1
            if (aimed != null && now >= nextSwat && admits(aimed, player) && serverRayHits(aimed, sentEye, player.yRotLast, player.xRotLast, player)) {
                gameMode.attack(player, aimed)
                player.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT, false)
                nextSwat = now + delay
                return@on stand()
            }
            val next = pick(player) ?: return@on stand()
            if (!aimAt(player, next)) return@on stand()
            aimedId = next.id
        }
    }

    private fun aimAt(player: LocalPlayer, fireball: Entity): Boolean {
        val eye = player.eyePosition
        val box = fireball.boundingBox.move(fireball.deltaMovement)
        val centre = box.center
        val aim = if (eye.distanceTo(centre) <= bound(fireball, player)) centre else RotationUtils.closestPoint(box, eye)
        val look = RotationUtils.look(eye, aim)
        return SilentAim.set(RotationUtils.continuous(player, look[0]), look[1], this, true)
    }

    private fun pick(player: LocalPlayer): Entity? {
        val level = mc.level ?: return null
        val eye = player.eyePosition
        return level.getEntities(player, player.boundingBox.inflate(range + 2.0)).filter { admits(it, player) }
            .map { it to RotationUtils.closestPoint(it.boundingBox.move(it.deltaMovement), eye).distanceTo(eye) }
            .filter { it.second <= bound(it.first, player) }
            .minByOrNull { it.second }?.first
    }

    private fun admits(entity: Entity, player: LocalPlayer): Boolean {
        if (entity !is AbstractHurtingProjectile || !entity.isAlive || entity.isRemoved) return false
        val wanted = when (entity) {
            is SmallFireball -> blaze
            is LargeFireball -> charge
            is DragonFireball -> dragon
            else -> false
        }
        if (!wanted || entity.tickCount < FRESH_TICKS || entity.owner === player) return false
        if (onlyClosing && !closing(entity, player)) return false
        return player.hasLineOfSight(entity)
    }

    private fun closing(fireball: Entity, player: LocalPlayer) =
        fireball.deltaMovement.dot(player.eyePosition.subtract(fireball.position())) > 0.0

    private fun bound(fireball: Entity, player: LocalPlayer) =
        minOf(range, HARD_REACH) - (REACH_SAFETY + if (closing(fireball, player)) 0.0 else fireball.deltaMovement.length())

    /** Whether the rotation the server last got would hit the fireball anywhere along its last tick of travel. */
    private fun serverRayHits(fireball: Entity, eye: Vec3, yaw: Float, pitch: Float, player: LocalPlayer): Boolean {
        val box = fireball.boundingBox
        val bound = bound(fireball, player)
        val end = eye.add(RotationUtils.dir(yaw, pitch).scale(HARD_REACH))
        val dx = fireball.xOld - fireball.x
        val dy = fireball.yOld - fireball.y
        val dz = fireball.zOld - fireball.z
        var t = 0.0
        while (t <= 1.0) {
            val at = box.move(dx * t, dy * t, dz * t)
            if (at.contains(eye)) return true
            val hit = at.clip(eye, end)
            if (hit.isPresent && hit.get().distanceTo(eye) <= bound) return true
            t += 0.25
        }
        return false
    }

    private fun stand() {
        aimedId = -1
        SilentAim.release(this)
    }

    override fun onDisable() {
        super.onDisable()
        stand()
    }
}
