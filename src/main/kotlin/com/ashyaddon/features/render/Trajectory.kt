package com.ashyaddon.features.render

import com.ashyaddon.utils.HypixelGame
import com.ashyaddon.utils.ItemTags
import com.odtheking.odin.clickgui.settings.impl.BooleanSetting
import com.odtheking.odin.clickgui.settings.impl.ColorSetting
import com.odtheking.odin.clickgui.settings.impl.NumberSetting
import com.odtheking.odin.clickgui.settings.impl.SelectorSetting
import com.odtheking.odin.events.RenderExtractEvent
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Category
import com.odtheking.odin.features.Module
import com.odtheking.odin.utils.Color
import com.odtheking.odin.utils.render.drawLine
import com.odtheking.odin.utils.render.drawWireFrameBox
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.tags.FluidTags
import net.minecraft.util.Mth
import net.minecraft.world.InteractionHand
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.decoration.ArmorStand
import net.minecraft.world.item.BowItem
import net.minecraft.world.item.Items
import net.minecraft.world.level.ClipContext
import net.minecraft.world.level.Level
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3

/**
 * Steps the projectile tick by tick with vanilla's gravity and drag. Hypixel runs 1.8 physics, where arrows
 * start off to the side and ignore the shooter's motion, and pearls apply gravity after drag.
 */
object Trajectory : Module(
    name = "(A) Trajectory",
    category = Category.RENDER,
    description = "Shows where arrows and ender pearls will land."
) {
    private enum class Mark(private val label: String) {
        BOX("Box"), CROSS("X");
        override fun toString() = label
    }

    private val bows by BooleanSetting("Bows", true, desc = "Shows where your arrows will land. A normal bow shows it while you pull it back; a shortbow shows it all the time. First person only.")
    private val pearls by BooleanSetting("Ender Pearls", true, desc = "Shows where an ender pearl will land while you hold one.")
    private val arc by BooleanSetting("Show Arc", true, desc = "Draws the whole flight path. Off leaves only the mark where it lands.")
    private val marker by SelectorSetting("Landing Mark", Mark.BOX, desc = "How the landing spot is marked: a small box, or an X flat on whatever it hits.")
    private val lineToLanding by BooleanSetting("Line To Landing", false, desc = "Draws a straight line from you to where it lands.")
    private val colour by ColorSetting("Color", Color(0xFF4FC3F7.toInt()), true, desc = "The colour of the arc and the landing mark.")
    private val width by NumberSetting("Line Width", 1.5, 0.5..5.0, 0.25, desc = "How thick the lines are drawn.")

    private const val MAX_TICKS = 200
    // a Terminator fires three arrows 5 degrees apart
    private const val TERMINATOR_SPREAD = 5f
    // keep the arc out of your face in first person
    private const val FIRST_PERSON_TRIM = 1.5

    private class Flight(val points: List<Vec3>, val end: Vec3, val face: Direction?, val entity: AABB?)

    init {
        on<RenderExtractEvent> {
            val player = mc.player ?: return@on
            val level = mc.level ?: return@on
            if (mc.gui.hud.isHidden || !mc.options.cameraType.isFirstPerson) return@on
            val partialTick = mc.deltaTracker.getGameTimeDeltaPartialTick(true)
            val flights = flights(level, partialTick)
            if (flights.isEmpty()) return@on
            val thickness = width.toFloat()
            val feet = player.getPosition(partialTick)
            for (flight in flights) {
                if (arc) {
                    val origin = flight.points.first()
                    val trimmed = flight.points.filter { it.distanceToSqr(origin) >= FIRST_PERSON_TRIM * FIRST_PERSON_TRIM }
                    if (trimmed.size >= 2) drawLine(trimmed, colour, false, thickness)
                }
                if (lineToLanding) drawLine(listOf(feet, flight.end), colour, false, thickness)
                when {
                    flight.entity != null -> drawWireFrameBox(flight.entity, colour, thickness, false)
                    flight.face == null -> {}
                    marker == Mark.BOX -> drawWireFrameBox(AABB.ofSize(flight.end, 0.5, 0.5, 0.5), colour, thickness, false)
                    else -> {
                        val face = flight.face
                        val normal = Vec3(face.stepX.toDouble(), face.stepY.toDouble(), face.stepZ.toDouble())
                        val u = if (face.axis == Direction.Axis.Y) Vec3(1.0, 0.0, 0.0) else Vec3(0.0, 1.0, 0.0)
                        val v = normal.cross(u)
                        val centre = flight.end.add(normal.scale(0.02))
                        val a = u.add(v).scale(0.3)
                        val b = u.subtract(v).scale(0.3)
                        drawLine(listOf(centre.subtract(a), centre.add(a)), colour, false, thickness)
                        drawLine(listOf(centre.subtract(b), centre.add(b)), colour, false, thickness)
                    }
                }
            }
        }
    }

    private fun flights(level: Level, partialTick: Float): List<Flight> {
        val player = mc.player ?: return emptyList()
        var held = player.mainHandItem
        var hand = InteractionHand.MAIN_HAND
        if (!held.`is`(Items.BOW) && !held.`is`(Items.ENDER_PEARL)) {
            held = player.offhandItem
            hand = InteractionHand.OFF_HAND
        }
        val pearl = held.`is`(Items.ENDER_PEARL) && pearls
        var power = 0f
        var terminator = false
        if (!pearl) {
            if (!held.`is`(Items.BOW) || !bows) return emptyList()
            terminator = ItemTags.skyblockId(held) == "TERMINATOR"
            val shortbow = terminator || ItemTags.loreAfter(held, "Shortbow:") != null
            power = if (shortbow) 1f else if (player.isUsingItem && player.usedItemHand == hand) BowItem.getPowerForTime(player.ticksUsingItem) else 0f
            if (power < 0.1f) return emptyList()
        }
        val eye = player.getEyePosition(partialTick)
        val yaw = player.getViewYRot(partialTick)
        val pitch = player.getViewXRot(partialTick)
        val legacy = HypixelGame.onHypixel()
        val speed = if (pearl) 1.5 else power * 3.0
        val gravity = if (pearl) 0.03 else 0.05
        val waterDrag = if (pearl) 0.8 else 0.6
        val dragFirst = pearl && !legacy
        var start = Vec3(eye.x, eye.y - 0.1, eye.z)
        if (legacy) {
            val yawRad = Math.toRadians(yaw.toDouble())
            start = start.add(-Math.cos(yawRad) * 0.16, 0.0, -Math.sin(yawRad) * 0.16)
        }
        val carried = if (legacy) Vec3.ZERO else player.knownMovement.let { Vec3(it.x, if (player.onGround()) 0.0 else it.y, it.z) }
        val offsets = if (terminator) floatArrayOf(0f, -TERMINATOR_SPREAD, TERMINATOR_SPREAD) else floatArrayOf(0f)
        return offsets.map { simulate(level, player, start, direction(yaw + it, pitch).scale(speed).add(carried), gravity, waterDrag, dragFirst) }
    }

    private fun direction(yaw: Float, pitch: Float): Vec3 {
        val yawRad = Math.toRadians(yaw.toDouble())
        val pitchRad = Math.toRadians(pitch.toDouble())
        return Vec3((-Mth.sin(yawRad) * Mth.cos(pitchRad)).toDouble(), (-Mth.sin(pitchRad)).toDouble(), (Mth.cos(yawRad) * Mth.cos(pitchRad)).toDouble()).normalize()
    }

    private fun simulate(level: Level, owner: Entity, start: Vec3, velocity: Vec3, gravity: Double, waterDrag: Double, dragFirst: Boolean): Flight {
        val points = arrayListOf(start)
        var pos = start
        var vel = velocity
        val floor = level.minY - 64.0
        repeat(MAX_TICKS) {
            if (dragFirst) vel = step(level, pos, vel, gravity, waterDrag, true)
            val next = pos.add(vel)
            val block = level.clip(ClipContext(pos, next, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, owner))
            val reach = if (block.type == HitResult.Type.MISS) next else block.location
            var hitEntity: Entity? = null
            var hitAt: Vec3? = null
            var nearest = Double.MAX_VALUE
            for (entity in level.getEntities(owner, AABB(pos, reach).inflate(1.0)) { it is LivingEntity && it !is ArmorStand && it.isAlive && !it.isSpectator }) {
                val clip = entity.boundingBox.inflate(0.3).clip(pos, reach)
                if (clip.isPresent && pos.distanceToSqr(clip.get()) < nearest) {
                    nearest = pos.distanceToSqr(clip.get())
                    hitEntity = entity
                    hitAt = clip.get()
                }
            }
            if (hitEntity != null && hitAt != null) {
                points.add(hitAt)
                return Flight(points, hitAt, null, hitEntity.boundingBox)
            }
            if (block.type != HitResult.Type.MISS) {
                points.add(reach)
                return Flight(points, reach, block.direction, null)
            }
            pos = next
            points.add(next)
            if (next.y < floor) return Flight(points, pos, null, null)
            if (!dragFirst) vel = step(level, next, vel, gravity, waterDrag, false)
        }
        return Flight(points, pos, null, null)
    }

    private fun step(level: Level, pos: Vec3, vel: Vec3, gravity: Double, waterDrag: Double, gravityFirst: Boolean): Vec3 {
        val drag = if (level.getFluidState(BlockPos.containing(pos)).`is`(FluidTags.WATER)) waterDrag else 0.99
        val y = if (gravityFirst) (vel.y - gravity) * drag else vel.y * drag - gravity
        return Vec3(vel.x * drag, y, vel.z * drag)
    }
}
