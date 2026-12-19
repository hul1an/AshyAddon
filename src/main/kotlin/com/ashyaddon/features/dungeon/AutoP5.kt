package com.ashyaddon.features.dungeon

import com.ashyaddon.utils.Hotbar
import com.ashyaddon.events.TickStartEvent
import com.ashyaddon.events.WorldChangeEvent
import com.ashyaddon.utils.RotationUtils
import com.ashyaddon.utils.ashyMessage
import com.mojang.blaze3d.platform.InputConstants
import com.odtheking.odin.clickgui.settings.RenderableSetting.Companion.withDependency
import com.odtheking.odin.clickgui.settings.impl.BooleanSetting
import com.odtheking.odin.clickgui.settings.impl.KeybindSetting
import com.odtheking.odin.clickgui.settings.impl.KeybindSetting.Companion.isDown
import com.odtheking.odin.clickgui.settings.impl.NumberSetting
import com.odtheking.odin.clickgui.settings.impl.SelectorSetting
import com.odtheking.odin.events.MessageEvent
import com.odtheking.odin.events.core.on
import com.odtheking.odin.events.core.onReceive
import com.odtheking.odin.features.Category
import com.odtheking.odin.features.Module
import com.odtheking.odin.utils.noControlCodes
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket
import net.minecraft.world.level.ClipContext
import net.minecraft.world.level.block.CarpetBlock
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import kotlin.math.floor
import kotlin.math.hypot

/**
 * M7 dragons: the enchant glyphs over a statue say which dragon is spawning. Walks you to its debuff spot,
 * picking between two at once by your class, and can fire Last Breath, Ice Spray and Soul Whip on cue.
 */
object AutoP5 : Module(
    name = "(A) Auto P5",
    category = Category.DUNGEON,
    description = "Runs around and debuffs the dragons in P5."
) {
    private enum class HealerTeam { Arch, Bers }

    private val healerTeam by SelectorSetting("Healer Priority", HealerTeam.Arch, desc = "Which class the healer stands with when the dragons spawn.")
    private val autoLastBreath by BooleanSetting("Auto Last Breath", false, desc = "While you hold Last Breath and look straight up in the dragon phase, draws it and lets go for you.")
    private val purpleDelay by NumberSetting("Purple Delay", 8, 1..15, 1, desc = "How long Last Breath is drawn before it is let go at the purple dragon.", unit = "t").withDependency { autoLastBreath }
    private val blueDelay by NumberSetting("Blue Delay", 8, 1..15, 1, desc = "How long Last Breath is drawn before it is let go at the blue dragon.", unit = "t").withDependency { autoLastBreath }
    private val orangeDelay by NumberSetting("Orange Delay", 8, 1..15, 1, desc = "How long Last Breath is drawn before it is let go at the orange dragon.", unit = "t").withDependency { autoLastBreath }
    private val redDelay by NumberSetting("Red Delay", 8, 1..15, 1, desc = "How long Last Breath is drawn before it is let go at the red dragon.", unit = "t").withDependency { autoLastBreath }
    private val greenDelay by NumberSetting("Green Delay", 8, 1..15, 1, desc = "How long Last Breath is drawn before it is let go at the green dragon.", unit = "t").withDependency { autoLastBreath }
    private val autoIceSpray by BooleanSetting("Auto Ice Spray", false, desc = "Uses Ice Spray Wand on the dragon for you.")
    private val iceSprayTick by NumberSetting("Ice Spray At", 1, 1..10, 1, desc = "When Ice Spray is thrown after a dragon starts spawning. Higher throws it sooner.").withDependency { autoIceSpray }
    private val autoSoulWhip by BooleanSetting("Auto Soul Whip", false, desc = "Uses Soul Whip for you.").withDependency { autoIceSpray }
    private val soulWhipTick by NumberSetting("Soul Whip Hold", 15, 15..50, 1, desc = "How many ticks after the Ice Spray the Soul Whip is let go.", unit = "t").withDependency { autoIceSpray && autoSoulWhip }
    private val stopPathKey by KeybindSetting("Stop Path Key", InputConstants.UNKNOWN, desc = "Stops the walk to a dragon the moment you press it.")

    private const val NECRON_P5 = "[BOSS] Necron: All this, for nothing..."
    private val SPAWNING = Regex("(?i)^\\S+\\s+is\\s+spawning.*")
    private val DRAGON_DEATHS = listOf(
        "[BOSS] Wither King: Oh, this one hurts!",
        "[BOSS] Wither King: My soul is disposable.",
        "[BOSS] Wither King: I have more of those.",
        "[BOSS] Wither King: Futile.",
        "[BOSS] Wither King: You just made a terrible mistake!",
        "[BOSS] Wither King: I am not impressed.",
        "[BOSS] Wither King: Your skills have faded humans."
    )
    private val TAB_CLASS = Regex("\\((Archer|Berserk(?:er)?|Healer|Mage|Tank)\\b")

    // p0 is the archer/tank team's order, p1 the healer's when it goes with arch
    private enum class Dragon(val label: String, val p0: Int, val p1: Int, val statueX: Double, val statueZ: Double, val stand: Vec3) {
        PURPLE("Purple", 0, 4, 56.0, 126.0, Vec3(56.5, 8.0, 123.5)),
        BLUE("Blue", 1, 0, 85.0, 94.0, Vec3(82.5, 6.0, 97.5)),
        RED("Red", 2, 1, 26.0, 59.0, Vec3(28.0, 6.0, 56.0)),
        GREEN("Green", 3, 2, 26.0, 94.0, Vec3(27.0, 6.0, 91.5)),
        ORANGE("Orange", 4, 3, 86.0, 56.0, Vec3(82.5, 6.0, 57.5))
    }
    private val MIDDLE = Vec3(54.5, 5.0, 76.5)

    private class Pending(val action: () -> Unit, var ticksLeft: Int)

    private var inP5 = false
    private val spawning = HashSet<Dragon>()
    private val drags = arrayOfNulls<Dragon>(2)
    private var iceSprayTicksLeft = 0
    private var waitingIceSpray = false
    private var waitingIceSprayTicks = 0
    private var lastBreathCharged = false
    private var lastBreathCharge = 0
    private val scheduled = ArrayList<Pending>()
    private var stopKeyWasDown = false

    init {
        on<WorldChangeEvent> { reset() }
        on<MessageEvent.Chat> { onChat(message.noControlCodes.trim()) }
        onReceive<ClientboundLevelParticlesPacket> {
            if (inP5 && particle().type == ParticleTypes.ENCHANT) {
                val x = floor(x()).toInt()
                val y = floor(y()).toInt()
                val z = floor(z()).toInt()
                mc.execute { glyph(x, y, z) }
            }
        }
        // a teleport mid-walk means the walk is off
        onReceive<ClientboundPlayerPositionPacket> { mc.execute { if (Walker.active()) Walker.watchTeleport() } }
        on<TickStartEvent> {
            pollStopKey()
            Walker.tick()
            tickScheduled()
            tickIceSpray()
            tickLastBreath()
            tickIceSprayUse()
        }
    }

    override fun onDisable() {
        val phase = inP5
        reset()
        inP5 = phase
        super.onDisable()
    }

    private fun reset() {
        val holdingKeys = lastBreathCharged || waitingIceSpray || scheduled.isNotEmpty()
        inP5 = false
        spawning.clear()
        drags.fill(null)
        iceSprayTicksLeft = 0
        waitingIceSpray = false
        waitingIceSprayTicks = 0
        lastBreathCharged = false
        scheduled.clear()
        Walker.cancel()
        if (holdingKeys) {
            mc.options.keyUse.setDown(false)
            mc.options.keyJump.setDown(false)
        }
    }

    private fun pollStopKey() {
        val down = mc.gui.screen() == null && stopPathKey != InputConstants.UNKNOWN && stopPathKey.isDown()
        if (down && !stopKeyWasDown && Walker.active()) {
            Walker.cancel()
            ashyMessage("Auto P5: path stopped.")
        }
        stopKeyWasDown = down
    }

    private fun onChat(line: String) {
        if (line == NECRON_P5) inP5 = true
        if (DRAGON_DEATHS.any { it in line }) walkTo(null)
        if (SPAWNING.matches(line)) Dragon.entries.firstOrNull { it.label.equals(line.substringBefore(' '), true) }?.let { walkTo(it) }
    }

    private fun glyph(x: Int, y: Int, z: Int) {
        if (y !in 14..19) return
        val dragon = when {
            x in 27..32 && z == 59 -> Dragon.RED
            x in 27..32 && z == 94 -> Dragon.GREEN
            x in 79..85 && z == 94 -> Dragon.BLUE
            x in 79..85 && z == 56 -> Dragon.ORANGE
            x == 56 -> Dragon.PURPLE
            else -> return
        }
        if (!spawning.add(dragon)) return
        schedule(160) { spawning.remove(dragon) }
        iceSprayTicksLeft = 100
        when {
            drags[0] == null -> drags[0] = dragon
            drags[1] == null && dragon != drags[0] -> {
                drags[1] = dragon
                walkTo(prioritised(drags[0]!!, dragon))
            }
            else -> walkTo(dragon)
        }
    }

    private fun prioritised(a: Dragon, b: Dragon): Dragon = when (dungeonClass()) {
        "Archer", "Tank" -> if (a.p0 < b.p0) a else b
        "Healer" -> if (healerTeam == HealerTeam.Arch) (if (a.p1 < b.p1) a else b) else (if (a.p0 > b.p0) a else b)
        else -> if (a.p0 > b.p0) a else b
    }

    private fun dungeonClass(): String? {
        val player = mc.player ?: return null
        val info = mc.connection?.getPlayerInfo(player.uuid) ?: return null
        val line = (info.tabListDisplayName?.string ?: info.profile.name).noControlCodes
        val found = TAB_CLASS.find(line)?.groupValues?.get(1) ?: return null
        return if (found.startsWith("Berserk")) "Berserk" else found
    }

    /** Walks to [dragon]'s debuff spot, or to the middle when null. */
    private fun walkTo(dragon: Dragon?) {
        if (!enabled) return
        swapTo("last breath", "Last Breath")
        if (dragon == null) Walker.start(MIDDLE, "Middle stand", lookUp = false)
        else Walker.start(dragon.stand, "${dragon.label} debuff", lookUp = true)
    }

    private fun tickScheduled() {
        if (scheduled.isEmpty()) return
        scheduled.forEach { it.ticksLeft-- }
        val due = scheduled.filter { it.ticksLeft <= 0 }
        scheduled.removeAll(due.toSet())
        due.forEach { it.action() }
    }

    private fun schedule(ticks: Int, action: () -> Unit) {
        scheduled += Pending(action, maxOf(1, ticks))
    }

    private fun tickIceSpray() {
        if (iceSprayTicksLeft <= 0) return
        iceSprayTicksLeft--
        if (!enabled || !autoIceSpray || iceSprayTicksLeft != iceSprayTick) return
        waitingIceSpray = true
        waitingIceSprayTicks = 0
        swapTo("ice spray", "Ice Spray")
        val player = mc.player
        if (player != null && player.onGround()) {
            mc.options.keyJump.setDown(true)
            schedule(2) { mc.options.keyJump.setDown(false) }
        }
    }

    // throws the spray on the way up from the jump, so it lands on the dragon
    private fun tickIceSprayUse() {
        val player = mc.player ?: return
        if (!waitingIceSpray) return
        waitingIceSprayTicks++
        val fraction = player.y - floor(player.y)
        if (fraction in 0.08..0.42 || waitingIceSprayTicks >= 6) {
            if (enabled && holding("ice spray")) mc.startUseItem()
            // after the spray is out, or the swap could land first and fire the wrong item
            if (autoSoulWhip) {
                schedule(2) { swapTo("soul whip", "Soul Whip") }
                schedule(3) { if (holding("soul whip")) mc.options.keyUse.setDown(true) }
                schedule(soulWhipTick) { mc.options.keyUse.setDown(false) }
            }
            waitingIceSpray = false
            waitingIceSprayTicks = 0
        }
    }

    private fun tickLastBreath() {
        val player = mc.player ?: return
        val holding = holding("last breath")
        if (holding && player.xRot < -70f) {
            if (!enabled || !autoLastBreath || player.y > 31.0 || lastBreathCharged) return
            lastBreathCharged = true
            val charge = ++lastBreathCharge
            mc.options.keyUse.setDown(true)
            schedule(lastBreathDelay(closestDragon())) {
                if (charge != lastBreathCharge) return@schedule
                mc.options.keyUse.setDown(false)
                schedule(1) { if (charge == lastBreathCharge) lastBreathCharged = false }
            }
        } else if (lastBreathCharged) {
            lastBreathCharged = false
            lastBreathCharge++
            mc.options.keyUse.setDown(false)
        }
    }

    private fun lastBreathDelay(dragon: Dragon) = when (dragon) {
        Dragon.RED -> redDelay
        Dragon.BLUE -> blueDelay
        Dragon.ORANGE -> orangeDelay
        Dragon.GREEN -> greenDelay
        Dragon.PURPLE -> purpleDelay
    }

    private fun closestDragon(): Dragon {
        val player = mc.player ?: return Dragon.PURPLE
        val px = floor(player.x)
        val pz = floor(player.z)
        return Dragon.entries.minBy { hypot(it.statueX - px, it.statueZ - pz) }
    }

    private fun holding(needle: String) = mc.player?.mainHandItem?.takeUnless { it.isEmpty }?.hoverName?.string?.noControlCodes?.lowercase()?.contains(needle) == true

    private fun swapTo(needle: String, label: String) {
        val player = mc.player ?: return
        val slot = (0 until 9).firstOrNull { player.inventory.getItem(it).hoverName.string.noControlCodes.lowercase().contains(needle) }
        if (slot == null) ashyMessage("Auto P5 needs $label in your hotbar.")
        else Hotbar.select(slot)
    }

    /** Walks to one spot with the movement keys, braking before it so it doesn't overshoot. */
    private object Walker {
        // a server move this far (1.85 blocks) mid-walk was a teleport
        private const val TELEPORT_SQ = 3.4225
        private var target: Vec3? = null
        private var lookUp = false
        private var jumpHeld = false
        private var teleportFrom: Vec3? = null

        fun active() = target != null

        fun start(to: Vec3, label: String, lookUp: Boolean) {
            cancel()
            target = to
            this.lookUp = lookUp
            ashyMessage("Auto P5: walking to $label.")
        }

        fun cancel() {
            target = null
            teleportFrom = null
            releaseKeys()
        }

        fun watchTeleport() {
            teleportFrom = mc.player?.position()
        }

        fun tick() {
            val to = target ?: return
            val player = mc.player
            val level = mc.level
            if (player == null || level == null) return cancel()
            teleportFrom?.let {
                teleportFrom = null
                if (player.position().distanceToSqr(it) >= TELEPORT_SQ) return cancel()
            }
            val dist = hypot(player.x - to.x, player.z - to.z)
            val motion = player.deltaMovement
            val speed = hypot(motion.x, motion.z)
            if (player.onGround() && dist <= 1.0) return finish()
            if (!player.onGround()) return airborne(to, dist)
            val onCarpet = level.getBlockState(player.blockPosition()).block is CarpetBlock || level.getBlockState(player.blockPosition().below()).block is CarpetBlock
            val toX = (to.x - player.x) / maxOf(dist, 1e-5)
            val toZ = (to.z - player.z) / maxOf(dist, 1e-5)
            val velDotTo = if (speed > 1e-5) motion.x / speed * toX + motion.z / speed * toZ else 0.0
            if (speed >= 0.02 && dist < 0.75 && velDotTo < -0.22) return brake(to, speed, onCarpet)
            // a low pitch lets the blocked-ahead check see the step to jump
            face(to, pitch = 18f)
            val (dot, cross) = dotAndCross(to)
            steer(dist, dot, cross, sprint = dist > 2.75 && !onCarpet && speed < 0.14, creep = dist < 1.15 || onCarpet || speed < 0.08)
            jumpIfBlocked()
        }

        private fun airborne(to: Vec3, dist: Double) {
            mc.options.keySprint.setDown(false)
            mc.options.keyJump.setDown(false)
            jumpHeld = false
            val landing = predictLanding()
            face(to, pitch = (RotationUtils.look(mc.player!!.eyePosition, to)[1]).coerceIn(-22f, 22f))
            if (hypot(to.x - landing.x, to.z - landing.z) <= 0.18) releaseMove()
            else dotAndCross(to).let { (dot, cross) -> steer(dist, dot, cross, sprint = false, creep = true) }
        }

        private fun predictLanding(): Vec3 {
            val player = mc.player!!
            val level = mc.level!!
            var x = player.x
            var y = player.y
            var z = player.z
            var (vx, vy, vz) = Triple(player.deltaMovement.x, player.deltaMovement.y, player.deltaMovement.z)
            for (i in 0 until 100) {
                val hit = level.clip(ClipContext(Vec3(x, y + 2.5, z), Vec3(x, level.minY.toDouble(), z), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player))
                val ground = if (hit.type == HitResult.Type.BLOCK) hit.location.y else null
                if (ground != null && (vy < -1e-4 || i > 2) && y <= ground + 0.14 && vy <= 0.08) break
                x += vx; y += vy; z += vz
                vy -= 0.08; vx *= 0.91; vz *= 0.91
                if (y < level.minY) break
            }
            return Vec3(x, y, z)
        }

        private fun brake(to: Vec3, speed: Double, onCarpet: Boolean) {
            val player = mc.player!!
            mc.options.keySprint.setDown(false)
            mc.options.keyJump.setDown(false)
            jumpHeld = false
            val motion = player.deltaMovement
            face(Vec3(player.x - motion.x, player.eyeY, player.z - motion.z), pitch = 2f)
            mc.options.keyUp.setDown(speed > 0.0143 && !(onCarpet && speed < 0.028))
            mc.options.keyDown.setDown(false)
            val cross = dotAndCross(to).second
            mc.options.keyLeft.setDown(speed > 0.028 && cross > 0.22)
            mc.options.keyRight.setDown(speed > 0.028 && cross < -0.22)
        }

        private fun face(at: Vec3, pitch: Float) {
            val player = mc.player!!
            val look = RotationUtils.look(Vec3(player.x, player.eyeY, player.z), at)
            val yaw = RotationUtils.continuous(player, look[0])
            player.yRot = yaw
            player.yHeadRot = yaw
            player.xRot = pitch
        }

        private fun dotAndCross(to: Vec3): Pair<Double, Double> {
            val player = mc.player!!
            val dx = to.x - player.x
            val dz = to.z - player.z
            val len = hypot(dx, dz)
            val tx = if (len > 1e-4) dx / len else 0.0
            val tz = if (len > 1e-4) dz / len else -1.0
            val yaw = Math.toRadians(player.yRot.toDouble())
            val fx = -kotlin.math.sin(yaw)
            val fz = kotlin.math.cos(yaw)
            return (fx * tx + fz * tz) to (fx * tz - fz * tx)
        }

        private fun steer(dist: Double, dot: Double, cross: Double, sprint: Boolean, creep: Boolean) {
            val options = mc.options
            options.keyUp.setDown(dot > if (creep) -0.06 else -0.35)
            options.keyDown.setDown(dot < if (creep) -0.74 else -0.55)
            options.keyLeft.setDown(cross > if (creep) 0.16 else 0.1)
            options.keyRight.setDown(cross < if (creep) -0.16 else -0.1)
            options.keySprint.setDown(sprint && dist > 1.15)
        }

        private fun jumpIfBlocked() {
            val player = mc.player!!
            val eye = player.eyePosition
            val reach = eye.add(Vec3.directionFromRotation(player.xRot, player.yRot).scale(4.5))
            val blocked = mc.level!!.clip(ClipContext(eye, reach, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player)).type == HitResult.Type.BLOCK
            if (blocked != jumpHeld) {
                jumpHeld = blocked
                mc.options.keyJump.setDown(blocked)
            }
        }

        private fun finish() {
            releaseKeys()
            if (lookUp) mc.player?.xRot = -90f
            target = null
        }

        private fun releaseMove() {
            val options = mc.options
            options.keyUp.setDown(false)
            options.keyDown.setDown(false)
            options.keyLeft.setDown(false)
            options.keyRight.setDown(false)
            options.keySprint.setDown(false)
        }

        private fun releaseKeys() {
            releaseMove()
            mc.options.keyJump.setDown(false)
            jumpHeld = false
        }
    }
}
