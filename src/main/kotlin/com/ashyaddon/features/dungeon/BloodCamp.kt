package com.ashyaddon.features.dungeon

import com.ashyaddon.events.TickStartEvent
import com.ashyaddon.events.WorldChangeEvent
import com.ashyaddon.utils.RotationUtils
import com.ashyaddon.utils.ServerClock
import com.ashyaddon.utils.SilentAim
import com.ashyaddon.utils.ashyMessage
import com.odtheking.odin.clickgui.settings.impl.BooleanSetting
import com.odtheking.odin.clickgui.settings.impl.NumberSetting
import com.odtheking.odin.events.MessageEvent
import com.odtheking.odin.events.RenderExtractEvent
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Category
import com.odtheking.odin.features.Module
import com.odtheking.odin.utils.Color
import com.odtheking.odin.utils.alert
import com.odtheking.odin.utils.handlers.ServerTick
import com.odtheking.odin.utils.noControlCodes
import com.odtheking.odin.utils.render.BoxStyle
import com.odtheking.odin.utils.render.drawLine
import com.odtheking.odin.utils.render.drawStyledBox
import com.odtheking.odin.utils.skyblock.dungeon.DungeonUtils
import com.odtheking.odin.utils.texture
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.player.LocalPlayer
import net.minecraft.network.chat.Component
import net.minecraft.world.InteractionHand
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.ai.attributes.Attributes
import net.minecraft.world.entity.decoration.ArmorStand
import net.minecraft.world.entity.monster.Giant
import net.minecraft.world.entity.monster.zombie.Zombie
import net.minecraft.world.entity.player.Player
import net.minecraft.world.phys.Vec3
import java.util.Locale
import net.minecraft.world.item.component.SwingAnimation

object BloodCamp : Module(
    name = "(A) Blood Camp",
    category = Category.DUNGEON,
    description = "Aims at the blood mobs as they land and kills them once the Watcher lets them move."
) {
    private val targetEsp by BooleanSetting("Blood Target ESP", true, desc = "Highlights the blood mobs as they spawn.")
    private val disableInInventory by BooleanSetting("Disable In Inventory", true, desc = "Stops while you have an inventory or a menu open.")
    private val clickOffset by NumberSetting("Blood Click Offset", 1, 0..8, 1, desc = "How many ticks before a predicted landing to prepare its first click.", unit = " ticks")
    private val autoAim by BooleanSetting("Blood Auto Aim", true, desc = "Aims at the blood mob, or where its skull will land if it hasn't spawned yet.")

    private const val ARRIVAL_TICKS = 40
    private const val AIM_AFTER_TICKS = 20
    private const val CLICK_GAP_TICKS = 2
    private const val FIRST_WAVE_SIZE = 4
    private const val ENOUGH = 25
    private const val REACH_SAFETY = 0.05
    private const val MAX_SURVIVAL_REACH = 3.0
    private const val TARGET_RADIUS_SQR = 36.0
    // the green the Watcher's mobs carry in their name
    private const val BLOOD_MARKER_GREEN = 0x00AA00
    private const val WATCHER_PREFIX = "[BOSS] The Watcher: "
    private const val RELEASE_LINE = "[BOSS] The Watcher: Let's see how you can handle this."
    private const val DONE_LINE = "[BOSS] The Watcher: You have proven yourself. You may pass."
    private val BOSS_NAMES = listOf("livid", "bonzo", "scarf", "professor", "thorn", "spirit bear")

    private class Mob(val entity: Entity, val startPos: Vec3, var tickStarted: Int = -1) {
        var moved = false
        var predicted: Vec3? = null

        fun moveTo(position: Vec3) {
            if (!moved && position.distanceToSqr(startPos) == 0.0) return
            if (!moved) {
                moved = true
                tickStarted = clientTicks
            }
            predicted = predict(startPos, position, clientTicks - tickStarted, ARRIVAL_TICKS)
        }
    }

    private class Target(val skullId: Int, val bodyId: Int, val firstWave: Boolean, val mappedTick: Int)

    private val tracked = HashMap<Int, Mob>()
    private var clientTicks = 0
    private var bloodOpenedTick = -1
    private var killCueServerTick = -1L
    private var killCueClientTick = -1

    private val targetsBySkull = HashMap<Int, Target>()
    private val groundedTargets = HashMap<Int, Target>()
    private val consumedSkulls = HashSet<Int>()
    private val stalledClicks = HashSet<Int>()
    private val watcherBodies = HashSet<Int>()
    private val firstWave = LinkedHashSet<Int>()
    private var rotated = false
    private var cueShown = false
    private var firstPackStarted = false
    private var lastClickTick = Int.MIN_VALUE
    private var aimedBodyId = -1
    private var aimedBodyTick = Int.MIN_VALUE

    init {
        on<MessageEvent.Chat> {
            val line = message.noControlCodes.trim()
            if (bloodOpenedTick < 0 && line.startsWith(WATCHER_PREFIX) && line.length > WATCHER_PREFIX.length) bloodOpenedTick = clientTicks
            if (line == RELEASE_LINE) {
                val openedAt = if (bloodOpenedTick < 0) clientTicks else bloodOpenedTick
                val moveTicks = moveTicks(maxOf(0, (clientTicks - openedAt) / 20))
                killCueServerTick = ServerTick.now + moveTicks
                killCueClientTick = clientTicks + moveTicks
            }
            if (line == DONE_LINE) {
                if (bloodOpenedTick >= 0) ashyMessage(String.format(Locale.ROOT, "Blood took %.1fs", (clientTicks - bloodOpenedTick) / 20.0))
                clearTargets()
                dropAim()
            }
        }

        on<TickStartEvent> {
            clientTicks++
            val self = mc.player ?: return@on
            val level = mc.level ?: return@on
            if (!inBlood()) {
                clearTargets()
                dropAim()
                cueShown = false
                return@on
            }
            trackSkulls(level)
            if (disableInInventory && mc.gui.screen() != null) return@on dropAim()
            val now = clientTicks
            val cueReady = killCueServerTick >= 0 && ServerTick.now >= killCueServerTick
            if (cueReady && !cueShown) {
                cueShown = true
                alert("§c§lKILL MOBS")
            }
            val skulls = active()
            val recentSkulls = tracked.values.sortedBy { it.tickStarted }.filter { it.moved && now - it.tickStarted <= 80 }
            val bodies = namedBodies(level, self)
            pruneTargets(level)
            fillFirstWave(bodies, recentSkulls)
            associate(recentSkulls, bodies, now)
            recoverGroundedBodies(recentSkulls, bodies, now)
            val target = selectTarget(level, now) ?: return@on aimAtLanding(self, skulls, now)
            val body = level.getEntity(target.bodyId) as? LivingEntity
            if (body == null || !body.isAlive || body.isRemoved || isWatcherBody(body)) {
                firstWave.remove(target.bodyId)
                groundedTargets.remove(target.bodyId)
                targetsBySkull.values.removeIf { it.bodyId == target.bodyId }
                return@on dropAim()
            }
            val aiming = aim(self, body.boundingBox.center.add(0.0, body.bbHeight * 0.25, 0.0))
            if (aimedBodyId != body.id) {
                aimedBodyId = body.id
                aimedBodyTick = now
            }
            val headingSent = aiming && now > aimedBodyTick && serverRayPointsAt(self, body)
            val stalled = ServerClock.stalled()
            if (!stalled) stalledClicks.remove(body.id)
            val groundedCueReady = firstWave.size >= FIRST_WAVE_SIZE && killCueClientTick >= 0 && clientTicks >= killCueClientTick
            val ready = firstWave.size >= FIRST_WAVE_SIZE && (cueReady || groundedCueReady) && headingSent && (!stalled || body.id !in stalledClicks)
            if (ready && (lastClickTick == Int.MIN_VALUE || now - lastClickTick >= CLICK_GAP_TICKS)) {
                click(self, body, now)
                if (stalled) stalledClicks.add(body.id)
            }
        }

        on<WorldChangeEvent> {
            tracked.clear()
            clientTicks = 0
            bloodOpenedTick = -1
            killCueServerTick = -1L
            killCueClientTick = -1
            clearTargets()
        }

        on<RenderExtractEvent> {
            if (!targetEsp || !inBlood()) return@on
            val self = mc.player ?: return@on
            val level = mc.level ?: return@on
            val ids = HashSet(firstWave).apply { targetsBySkull.values.forEach { add(it.bodyId) }; addAll(groundedTargets.keys) }
            for (id in ids) {
                val body = level.getEntity(id) as? LivingEntity ?: continue
                if (body.isRemoved || isWatcherBody(body)) continue
                val color = if (id in firstWave) Color(0xFF00FFFF.toInt()) else Color(0xFFFF00FF.toInt())
                drawStyledBox(body.boundingBox.inflate(0.12), color, BoxStyle.OUTLINE, false)
                drawLine(listOf(self.eyePosition, body.boundingBox.center), color, false, 1.3f)
            }
        }
    }

    override fun onDisable() {
        clearTargets()
        dropAim()
        super.onDisable()
    }

    // ticks from the release line until the Watcher's mobs may be hit, by how long blood has been open
    private fun moveTicks(seconds: Int) = when (seconds) {
        in 31 until 34 -> 36
        in 28 until 31 -> 33
        in 25 until 28 -> 30
        in 22 until 25 -> 27
        in 1 until 22 -> 24
        else -> seconds + 3
    }

    private fun inBlood() = DungeonUtils.inClear && DungeonUtils.currentRoomName == "Blood"

    private fun predict(start: Vec3, current: Vec3, elapsed: Int, target: Int): Vec3 =
        if (elapsed <= 0) current else current.add(current.subtract(start).scale((target - elapsed).toDouble() / elapsed))

    // the codec base is the last position the server sent, ahead of the interpolated one
    private fun trackSkulls(level: ClientLevel) {
        if (tracked.size < ENOUGH) for (entity in level.entitiesForRendering()) {
            if (entity !is ArmorStand || entity.getItemBySlot(EquipmentSlot.HEAD).texture !in BloodSkulls.MOBS) continue
            tracked.getOrPut(entity.id) { Mob(entity, entity.positionCodec.base, clientTicks) }
        }
        for (mob in tracked.values) if (!mob.entity.isRemoved) mob.moveTo(mob.entity.positionCodec.base)
    }

    private fun active() = tracked.values.filter { it.moved && clientTicks - it.tickStarted < ARRIVAL_TICKS + 1 && it.predicted != null }
        .sortedBy { it.tickStarted + ARRIVAL_TICKS }

    private fun associate(skulls: List<Mob>, bodies: Map<Int, LivingEntity>, now: Int) {
        val claimed = HashSet(firstWave).apply { addAll(groundedTargets.keys); targetsBySkull.values.forEach { add(it.bodyId) } }
        for (skull in skulls) {
            val predicted = skull.predicted ?: continue
            if (skull.entity.id in consumedSkulls || now - skull.tickStarted < ARRIVAL_TICKS - clickOffset) continue
            val closest = bodies.values.filter { it.id !in claimed && it.position().distanceToSqr(predicted) <= TARGET_RADIUS_SQR }
                .minByOrNull { it.position().distanceToSqr(predicted) } ?: continue
            val target = Target(skull.entity.id, closest.id, closest.id in firstWave, now)
            targetsBySkull[target.skullId] = target
            consumedSkulls.add(target.skullId)
            claimed.add(target.bodyId)
        }
    }

    private fun recoverGroundedBodies(skulls: List<Mob>, bodies: Map<Int, LivingEntity>, now: Int) {
        if (!firstPackStarted) return
        val claimed = HashSet(firstWave).apply { addAll(groundedTargets.keys); targetsBySkull.values.forEach { add(it.bodyId) } }
        for (body in bodies.values.filter { it.id !in claimed }.sortedBy { it.id }) {
            val skullId = skulls.filter { it.entity.id !in consumedSkulls }.minByOrNull { it.tickStarted }?.entity?.id ?: -1
            if (skullId >= 0) consumedSkulls.add(skullId)
            groundedTargets[body.id] = Target(skullId, body.id, false, now)
            claimed.add(body.id)
        }
    }

    private fun fillFirstWave(bodies: Map<Int, LivingEntity>, recentSkulls: List<Mob>) {
        if (!firstPackStarted && (recentSkulls.isNotEmpty() || (killCueServerTick >= 0 && bodies.isNotEmpty()))) firstPackStarted = true
        if (firstPackStarted && firstWave.size < FIRST_WAVE_SIZE) {
            bodies.values.filter { it.id !in firstWave }.sortedBy { it.id }.take(FIRST_WAVE_SIZE - firstWave.size).forEach { firstWave.add(it.id) }
        }
    }

    private fun alive(level: ClientLevel, id: Int) = (level.getEntity(id) as? LivingEntity)?.let { it.isAlive && !it.isRemoved } == true

    private fun selectTarget(level: ClientLevel, now: Int): Target? {
        firstWave.firstOrNull { alive(level, it) }?.let { return Target(-1, it, true, now) }
        val predicted = targetsBySkull.values.filter { !it.firstWave && alive(level, it.bodyId) }.minByOrNull { it.mappedTick }
        val grounded = groundedTargets.values.filter { alive(level, it.bodyId) }.minByOrNull { it.mappedTick }
        return if (predicted == null || (grounded != null && predicted.mappedTick > grounded.mappedTick)) grounded else predicted
    }

    private fun aimAtLanding(self: LocalPlayer, skulls: List<Mob>, now: Int) {
        if (!autoAim) return dropAim()
        val skull = skulls.firstOrNull { it.predicted != null && now - it.tickStarted >= AIM_AFTER_TICKS } ?: return dropAim()
        aim(self, skull.predicted!!.add(0.0, 1.0, 0.0))
    }

    private fun aim(self: LocalPlayer, point: Vec3): Boolean {
        if (!autoAim) {
            dropAim()
            return false
        }
        val look = RotationUtils.look(self.eyePosition, point)
        if (!SilentAim.set(RotationUtils.continuous(self, look[0]), look[1], this, false)) return false
        rotated = true
        return true
    }

    private fun serverRayReaches(self: LocalPlayer, body: LivingEntity): Boolean {
        val eye = SilentAim.sentEye(self)
        val reach = minOf(MAX_SURVIVAL_REACH, self.getAttributeValue(Attributes.ENTITY_INTERACTION_RANGE)) - REACH_SAFETY
        if (reach <= 0.0 || eye.distanceTo(RotationUtils.closestPoint(body.boundingBox, eye)) > reach) return false
        return serverRayIntersects(self, body, reach)
    }

    private fun serverRayPointsAt(self: LocalPlayer, body: LivingEntity): Boolean {
        val eye = SilentAim.sentEye(self)
        return serverRayIntersects(self, body, eye.distanceTo(body.boundingBox.center) + body.bbWidth + body.bbHeight + 1.0)
    }

    // along the rotation the server last got, not the one on screen
    private fun serverRayIntersects(self: LocalPlayer, body: LivingEntity, length: Double): Boolean {
        val eye = SilentAim.sentEye(self)
        val end = eye.add(RotationUtils.dir(self.yRotLast, self.xRotLast).scale(length))
        return body.boundingBox.inflate(0.02).clip(eye, end).isPresent
    }

    private fun click(self: LocalPlayer, body: LivingEntity, now: Int) {
        if (serverRayReaches(self, body)) mc.gameMode?.attack(self, body)
        self.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT, false)
        lastClickTick = now
    }

    private fun namedBodies(level: ClientLevel, self: LocalPlayer): Map<Int, LivingEntity> {
        val bodies = HashMap<Int, LivingEntity>()
        val nameplates = level.entitiesForRendering().filterIsInstance<ArmorStand>().filter { it.customName != null }
        for (stand in nameplates) {
            val name = stand.customName!!.string.noControlCodes.lowercase(Locale.ROOT)
            val body = level.getEntity(stand.id - 1) as? LivingEntity ?: continue
            if (("watcher" in name || "watchful" in name) && isBloodBody(body, self, stand)) watcherBodies.add(body.id)
        }
        val candidates = level.entitiesForRendering().filterIsInstance<LivingEntity>().filter {
            (it is Player || it is Zombie || it is Giant) && it !== self && it.isAlive && !it.isRemoved && !isWatcherBody(it) && insideBloodRoom(it)
        }
        for (stand in nameplates) {
            val name = stand.customName!!
            if (!eligibleNameplate(name, name.string.noControlCodes.trim()) || !insideBloodRoom(stand)) continue
            val below = level.getEntity(stand.id - 1) as? LivingEntity
            if (below != null && isBloodBody(below, self, stand) && !isWatcherBody(below) && insideBloodRoom(below)) {
                bodies[below.id] = below
                continue
            }
            candidates.filter { isBloodBody(it, self, stand) }.minByOrNull { it.position().distanceToSqr(stand.position()) }?.let { bodies[it.id] = it }
        }
        return bodies
    }

    private fun eligibleNameplate(component: Component, plain: String): Boolean {
        val lower = plain.lowercase(Locale.ROOT)
        if ("watchful" in lower || "watcher" in lower || lower == "armor stand") return false
        return BOSS_NAMES.any { it in lower } || hasBloodMarker(component)
    }

    // the room's 32-block tiles start at x/z -200
    private fun insideBloodRoom(entity: Entity): Boolean {
        val room = DungeonUtils.currentRoom ?: return false
        if (room.name != "Blood") return false
        val tileX = Math.floorDiv(entity.blockX + 200, 32)
        val tileZ = Math.floorDiv(entity.blockZ + 200, 32)
        return room.tiles.any { it.x == tileX && it.z == tileZ }
    }

    private fun isBloodBody(body: LivingEntity, self: LocalPlayer, stand: ArmorStand): Boolean {
        if (!(body is Player || body is Zombie || body is Giant) || body === self || !body.isAlive || body.isRemoved) return false
        if (body.y > stand.y || stand.y - body.y > body.bbHeight + 2.5) return false
        val x = body.x - stand.x
        val z = body.z - stand.z
        return x * x + z * z <= 0.5625
    }

    private fun isWatcherBody(body: LivingEntity): Boolean {
        val name = body.name.string.noControlCodes.lowercase(Locale.ROOT)
        return body.id in watcherBodies || "watcher" in name || "watchful" in name
    }

    private fun hasBloodMarker(component: Component): Boolean {
        val colour = component.style.color
        if (colour != null && (colour.value and 0xFFFFFF) == BLOOD_MARKER_GREEN) return true
        return component.siblings.any { hasBloodMarker(it) }
    }

    private fun pruneTargets(level: ClientLevel) {
        targetsBySkull.entries.removeIf { !alive(level, it.value.bodyId) }
        groundedTargets.entries.removeIf { !alive(level, it.key) }
    }

    private fun clearTargets() {
        targetsBySkull.clear()
        groundedTargets.clear()
        consumedSkulls.clear()
        stalledClicks.clear()
        watcherBodies.clear()
        firstWave.clear()
        firstPackStarted = false
        lastClickTick = Int.MIN_VALUE
        aimedBodyId = -1
        aimedBodyTick = Int.MIN_VALUE
    }

    private fun dropAim() {
        if (!rotated) return
        SilentAim.release(this)
        rotated = false
    }
}
