package com.ashyaddon.features.variants

import com.ashyaddon.events.MotionEvent
import com.ashyaddon.events.TickStartEvent
import com.ashyaddon.events.WorldChangeEvent
import com.ashyaddon.utils.RotationUtils
import com.ashyaddon.utils.ServerClock
import com.ashyaddon.utils.SilentAim
import com.ashyaddon.utils.SimonSaysSolver
import com.ashyaddon.utils.ashyMessage
import com.odtheking.odin.clickgui.settings.RenderableSetting.Companion.withDependency
import com.odtheking.odin.clickgui.settings.impl.BooleanSetting
import com.odtheking.odin.clickgui.settings.impl.NumberSetting
import com.odtheking.odin.events.BlockUpdateEvent
import com.odtheking.odin.events.MessageEvent
import com.odtheking.odin.events.TickEvent
import com.odtheking.odin.events.core.on
import com.odtheking.odin.events.core.onReceive
import com.odtheking.odin.features.Category
import com.odtheking.odin.features.Module
import com.odtheking.odin.utils.noControlCodes
import com.odtheking.odin.utils.skyblock.dungeon.DungeonUtils
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.player.LocalPlayer
import net.minecraft.core.BlockPos
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket
import net.minecraft.util.Mth
import net.minecraft.world.level.block.ButtonBlock
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Presses the P3 Simon Says buttons in order: turns the server-side aim onto the next button a little at a time
 * and right clicks once the server has seen us facing it.
 */
object AshySimonSays : Module(
    name = "(A) Simon Says",
    category = Category.BOSS,
    description = "Does the P3 Simon Says device for you while you stand on it."
) {
    private val autoStart by BooleanSetting("Auto Start", true, desc = "Presses the start button for you. Off, the first press is yours.")
    private val startDelay by NumberSetting("Start Delay", 80.0, 0.0..500.0, 5.0, desc = "How long after Goldor's line the start button is first pressed.", unit = "ms").withDependency { autoStart }
    private val maxYaw by NumberSetting("Max Yaw", 15.0, 10.0..25.0, 1.0, desc = "How far the aim may turn left or right in one tick.")
    private val maxPitch by NumberSetting("Max Pitch", 10.0, 10.0..25.0, 1.0, desc = "How far the aim may turn up or down in one tick.")
    private val dungeonsOnly by BooleanSetting("Dungeons Only", true, desc = "Only works in a dungeon.")
    private val progressChat by BooleanSetting("Progress In Party Chat", true, desc = "Says in party chat how far through the device you are, like SS 2/5.")

    private const val TERMINALS_LINE = "[BOSS] Goldor: Who dares trespass into my domain?"
    private const val DEVICE_X = 108.0
    private const val DEVICE_Y = 120.0
    private const val DEVICE_Z = 94.0
    private const val DEVICE_RADIUS = 2.0
    private const val STALL_MS = 8000L

    private var seenCompletions = SimonSaysSolver.completions()
    private var rotationTicks = 0
    private var aiming = false
    private var headingOnWire = false
    private var lastProgressAt = 0L
    private var lastOrderSize = 0
    private var lastNeeded = 0
    private var aimFor: BlockPos? = null
    private var aimPoint = Vec3.ZERO
    private val startPresses = ArrayList<Long>()

    private val popup by TextHUD("Simon Says Progress", "How far through the device you are.", example = { "§dSS 3/5" }) {
        if (System.currentTimeMillis() <= popupUntil) popupText else null
    }
    private var popupText = ""
    private var popupUntil = 0L

    init {
        on<TickStartEvent> {
            val player = mc.player ?: return@on
            val level = mc.level ?: return@on
            if (inDungeon()) SimonSaysSolver.onTick(level)
            val done = SimonSaysSolver.completions()
            if (done != seenCompletions) {
                seenCompletions = done
                if (onDevice(player)) progress(SimonSaysSolver.lastRound())
            }
            if (!onDevice(player)) return@on releaseAim()
            val order = SimonSaysSolver.clickOrder()
            if (order.isEmpty()) {
                releaseAim()
                return@on progressed()
            }
            if (stalled(order.size, SimonSaysSolver.clickNeeded())) return@on
            if (SimonSaysSolver.firstPhase()) {
                rotationTicks = 0
                if (SimonSaysSolver.skipPending() && order.size >= 2) turnTo(player, aimAt(order[1].west()), random(0.0, 2.0).toFloat())
                else releaseAim()
                return@on
            }
            if (!SimonSaysSolver.roundUp(level)) {
                rotationTicks = 0
                return@on turnTo(player, blockShape(level, order[0]), random(0.0, 2.0).toFloat())
            }
            rotationTicks++
            val needed = SimonSaysSolver.clickNeeded()
            if (needed >= order.size) return@on releaseAim()
            val button = order[needed].west()
            if (level.getBlockState(button).block !is ButtonBlock) return@on releaseAim()
            if (SimonSaysSolver.powered(level.getBlockState(button))) {
                SimonSaysSolver.pressed(needed)
                rotationTicks = 0
                return@on progressed()
            }
            // turn slower on the first ticks toward a new button
            val slack = max(random(0.0, 5.0).toFloat() - (3 - rotationTicks).coerceIn(0, 3) * 2, 0f)
            turnTo(player, aimAt(button), slack)
            if (headingOnWire && mc.rightClickDelay <= 0 && rightClick(player, button) && SimonSaysSolver.powered(level.getBlockState(button))) {
                SimonSaysSolver.pressed(needed)
                rotationTicks = 0
                progressed()
            }
        }
        on<MotionEvent.Post> { if (aiming) headingOnWire = true }
        onReceive<ClientboundPlayerPositionPacket> {
            mc.execute {
                if (aiming) {
                    releaseAim()
                    rotationTicks = 0
                }
            }
        }
        on<BlockUpdateEvent> {
            val level = mc.level ?: return@on
            if (mc.player != null && inDungeon()) SimonSaysSolver.onBlockUpdate(level, pos, old, updated)
        }
        on<MessageEvent.Chat> {
            if (!autoStart || message.noControlCodes != TERMINALS_LINE) return@on
            val player = mc.player ?: return@on
            if (!onDevice(player) || (mc.hitResult as? BlockHitResult)?.blockPos != SimonSaysSolver.START_BUTTON) return@on
            CompletableFuture.delayedExecutor(startDelay.toLong(), TimeUnit.MILLISECONDS).execute {
                mc.execute {
                    clickStart()
                    // press again 3 and 5 server ticks later in case the first was too early
                    startPresses.add(ServerClock.ticks + 3)
                    startPresses.add(ServerClock.ticks + 5)
                }
            }
            SimonSaysSolver.expectSkip()
        }
        on<TickEvent.Server> {
            mc.execute {
                if (startPresses.removeIf { it <= ServerClock.ticks }) clickStart()
            }
        }
        on<WorldChangeEvent> {
            SimonSaysSolver.onWorldLoad()
            rotationTicks = 0
            startPresses.clear()
            releaseAim()
        }
    }

    override fun onEnable() {
        SimonSaysSolver.onWorldLoad()
        mc.level?.let { SimonSaysSolver.notTheFirstSequence(it) }
        rotationTicks = 0
        progressed()
        super.onEnable()
    }

    override fun onDisable() {
        releaseAim()
        super.onDisable()
    }

    private fun inDungeon() = !dungeonsOnly || DungeonUtils.inDungeons

    private fun onDevice(player: LocalPlayer): Boolean {
        val dy = player.y - DEVICE_Y
        if (dy < -0.5 || dy > 1.5) return false
        val dx = DEVICE_X - player.x
        val dz = DEVICE_Z - player.z
        return sqrt(dx * dx + dz * dz) < DEVICE_RADIUS
    }

    /** Uses the item along the server-side aim: points the camera there for the raycast, then puts it back. */
    private fun rightClick(player: LocalPlayer, button: BlockPos): Boolean {
        val cameraYaw = player.yRot
        val cameraPitch = player.xRot
        val crosshair = mc.hitResult
        val crosshairEntity = mc.crosshairPickEntity
        RotationUtils.face(player, SilentAim.sentYaw(player), SilentAim.sentPitch(player))
        try {
            val pick = player.raycastHitResult(1f, player)
            if (pick !is BlockHitResult || pick.type != HitResult.Type.BLOCK || pick.blockPos != button) return false
            mc.hitResult = pick
            mc.crosshairPickEntity = null
            mc.startUseItem()
            return true
        } finally {
            player.yRot = cameraYaw
            player.xRot = cameraPitch
            mc.hitResult = crosshair
            mc.crosshairPickEntity = crosshairEntity
        }
    }

    private fun aimAt(button: BlockPos): AABB {
        if (button != aimFor) {
            aimFor = button
            // somewhere on the button's face
            aimPoint = Vec3(button.x + 0.875, button.y + random(0.4375, 0.5625), button.z + random(0.375, 0.625))
        }
        return AABB(aimPoint, aimPoint)
    }

    private fun turnTo(player: LocalPlayer, box: AABB, slack: Float) {
        val eye = SilentAim.sentEye(player)
        var step = RotationUtils.stepToBox(eye, box, SilentAim.sentYaw(player), SilentAim.sentPitch(player), maxYaw.toFloat() + slack, maxPitch.toFloat() + slack, 0f)
        val exact = RotationUtils.look(eye, box.center)
        val yawGap = RotationUtils.wrapDegrees(exact[0] - step[0])
        val pitchGap = exact[1] - step[1]
        if (abs(yawGap) <= 1f && abs(pitchGap) <= 1f) step = floatArrayOf(step[0] + yawGap, exact[1])
        // rounded like SilentAim will, or a held aim would look like a new one every tick
        val yaw = RotationUtils.mouseStep(player.yRotLast, step[0])
        val pitch = Mth.clamp(RotationUtils.mouseStep(player.xRotLast, step[1]), -90f, 90f)
        val unchanged = aiming && SilentAim.active && abs(SilentAim.yaw - yaw) < 0.001f && abs(SilentAim.pitch - pitch) < 0.001f
        if (!unchanged && SilentAim.set(yaw, pitch, this)) {
            aiming = true
            headingOnWire = false
        }
    }

    private fun clickStart() {
        val player = mc.player ?: return
        if (!enabled || !onDevice(player)) return
        if ((mc.hitResult as? BlockHitResult)?.blockPos == SimonSaysSolver.START_BUTTON) mc.startUseItem()
    }

    private fun progressed() {
        lastProgressAt = System.currentTimeMillis()
        lastOrderSize = SimonSaysSolver.clickOrder().size
        lastNeeded = SimonSaysSolver.clickNeeded()
    }

    private fun stalled(size: Int, needed: Int): Boolean {
        if (size != lastOrderSize || needed != lastNeeded) {
            progressed()
            return false
        }
        if (System.currentTimeMillis() - lastProgressAt <= STALL_MS) return false
        ashyMessage("§cSimon Says stopped: the device stopped responding. Press the rest by hand.")
        releaseAim()
        SimonSaysSolver.reset()
        progressed()
        return true
    }

    private fun progress(round: Int) {
        val line = "SS $round/5"
        if (progressChat && !mc.hasSingleplayerServer()) mc.connection?.sendCommand("pc $line")
        popupText = "§d$line"
        popupUntil = System.currentTimeMillis() + 2000
    }

    private fun releaseAim() {
        headingOnWire = false
        aimFor = null
        if (aiming) {
            aiming = false
            SilentAim.release(this)
        }
    }

    private fun random(min: Double, max: Double) = Math.random() * (max - min) + min

    private fun blockShape(level: ClientLevel, pos: BlockPos): AABB {
        val shape = level.getBlockState(pos).getShape(level, pos)
        return if (shape.isEmpty) AABB(pos) else shape.bounds().move(pos)
    }
}
