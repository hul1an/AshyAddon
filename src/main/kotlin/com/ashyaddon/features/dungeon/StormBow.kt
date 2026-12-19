package com.ashyaddon.features.dungeon

import com.ashyaddon.events.TickStartEvent
import com.ashyaddon.events.WorldChangeEvent
import com.ashyaddon.utils.KeyState
import com.ashyaddon.utils.SilentSwap
import com.odtheking.odin.clickgui.settings.RenderableSetting.Companion.withDependency
import com.odtheking.odin.clickgui.settings.impl.BooleanSetting
import com.odtheking.odin.clickgui.settings.impl.NumberSetting
import com.odtheking.odin.clickgui.settings.impl.StringSetting
import com.odtheking.odin.events.TickEvent
import com.odtheking.odin.events.core.on
import com.odtheking.odin.events.core.onReceive
import com.odtheking.odin.features.Category
import com.odtheking.odin.features.Module
import com.odtheking.odin.utils.noControlCodes
import net.minecraft.client.player.LocalPlayer
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket
import net.minecraft.sounds.SoundEvents
import net.minecraft.world.phys.Vec3

/**
 * Times the M7 Storm bow shot off server ticks from Storm's opening line, optionally walks you to the spot
 * (forward from the pad, back along the lane, crouch at the edge) and lets the arrow go on time.
 */
object StormBow : Module(
    name = "(A) Storm Bow",
    category = Category.BOSS,
    description = "Times your M7 Storm bow shot, and can walk you there and release it."
) {
    private val autoRelease by BooleanSetting("Auto Release", false, desc = "Lets the arrow go on its own at the time below.")
    private val releaseTime by NumberSetting("Release Time", 34.25, 20.0..45.0, 0.05, desc = "Seconds into the fight the shot is due. With Auto Release off, a sound plays instead.", unit = "s")
    private val autoWalk by BooleanSetting("Auto Walk", false, desc = "Walks you into position before the shot.")
    private val walkStartTime by NumberSetting("Walk Start Time", 30.0, 20.0..45.0, 0.05, desc = "How far into the fight the walk begins.", unit = "s").withDependency { autoWalk }
    private val bow by StringSetting("Held Bow", "Last Breath", 64, desc = "The bow it waits for you to hold. Part of the name is enough.", placeholder = "")
    private val swapTo by StringSetting("Swap To", "Terminator", 64, desc = "What to hold once the shot has gone.", placeholder = "")

    private const val STORM_START = "[BOSS] Storm: Pathetic Maxor, just like expected."
    private const val STORM_END = "[BOSS] Storm: I should have known that I stood no chance."
    // the pad you start the walk from, and the lane you back down
    private const val WALK_X = 88.5
    private const val WALK_Z = 74.5
    private const val WALK_RADIUS_SQ = 2.25
    private const val FLOOR_MIN_Y = 168.0
    private const val FLOOR_MAX_Y = 170.0
    private const val WALK_TICKS = 14
    private const val BACK_MIN_X = 53.5
    private const val BACK_MAX_X = 59.5
    private const val BAND_MIN_Z = 63.5
    private const val BAND_MAX_Z = 69.5
    private const val CROUCH_X = 36.5
    private const val BACK_HOLD_MS = 500L
    private const val CROUCH_HOLD_MS = 1000L

    @Volatile private var serverTicks = 0
    @Volatile private var running = false
    @Volatile private var releaseFired = false
    @Volatile private var releaseNow = false
    @Volatile private var pendingNotify = false
    private var walkForwardStarted = false
    private var walkForwardDone = false
    private var walkBackStarted = false
    private var crouchHeld = false
    private var crouchReleased = false
    private var walkAbandoned = false
    private var walkTicksRemaining = 0
    private var crouchStartTime = 0L
    private var swapTickDelay = -1
    private var ownsUse = false
    private var ownsCrouchToggle = false

    init {
        onReceive<ClientboundSystemChatPacket> {
            val message = content().string.noControlCodes
            if (STORM_START in message) {
                serverTicks = 0
                running = true
                releaseFired = false
                releaseNow = false
                pendingNotify = false
                mc.execute { resetWalk() }
            }
            if (STORM_END in message) {
                running = false
                mc.execute { resetWalk() }
            }
        }
        on<TickEvent.Server> {
            if (!running) return@on
            serverTicks++
            if (!releaseFired && serverTicks * 0.05 >= releaseTime) {
                releaseFired = true
                if (autoRelease) releaseNow = true else pendingNotify = true
            }
        }
        on<TickStartEvent> {
            val self = mc.player ?: return@on
            if (pendingNotify) {
                pendingNotify = false
                self.playSound(SoundEvents.EXPERIENCE_ORB_PICKUP, 1f, 1f)
            }
            if (releaseNow) {
                releaseNow = false
                releaseBow(self)
            }
            tickSwap(self)
            startWalkWhenDue(self)
            tickAutoWalk(self)
        }
        on<WorldChangeEvent> { reset() }
    }

    override fun onEnable() {
        reset()
        super.onEnable()
    }

    override fun onDisable() {
        reset()
        super.onDisable()
    }

    private fun releaseBow(self: LocalPlayer) {
        val connection = mc.connection ?: return
        if (!holding(self, bow.trim())) return
        self.releaseUsingItem()
        connection.send(ServerboundPlayerActionPacket(ServerboundPlayerActionPacket.Action.RELEASE_USE_ITEM, BlockPos.ZERO, Direction.DOWN))
        self.playSound(SoundEvents.EXPERIENCE_ORB_PICKUP, 1f, 1.5f)
        swapTickDelay = 2
    }

    /** Lets go of use, presses it again so the Terminator keeps firing, then swaps to it. */
    private fun tickSwap(self: LocalPlayer) {
        if (swapTickDelay < 0) return
        when (swapTickDelay) {
            2 -> mc.options.keyUse.isDown = false
            1 -> {
                mc.options.keyUse.isDown = true
                ownsUse = true
            }
            0 -> {
                val wanted = swapTo.trim().lowercase()
                if (wanted.isNotEmpty()) {
                    val slot = (0 until 9).firstOrNull { val stack = self.inventory.getItem(it); !stack.isEmpty && wanted in stack.hoverName.string.lowercase() }
                    if (slot != null && self.inventory.selectedSlot != slot) {
                        self.inventory.selectedSlot = slot
                        mc.gameMode?.ensureHasSentCarriedItem()
                    }
                }
                releaseUse()
            }
        }
        swapTickDelay--
    }

    private fun holding(self: LocalPlayer, name: String): Boolean {
        if (!SilentSwap.free()) return false
        val held = self.mainHandItem
        return !held.isEmpty && (name.isEmpty() || name.lowercase() in held.hoverName.string.lowercase())
    }

    private fun startWalkWhenDue(self: LocalPlayer) {
        if (!autoWalk || walkForwardStarted || !running || serverTicks * 0.05 < walkStartTime) return
        val at = self.position()
        val dx = at.x - WALK_X
        val dz = at.z - WALK_Z
        if (dx * dx + dz * dz <= WALK_RADIUS_SQ && onFloor(at)) {
            walkForwardStarted = true
            walkTicksRemaining = WALK_TICKS
            mc.options.keyUp.isDown = true
        }
    }

    private fun tickAutoWalk(self: LocalPlayer) {
        if (!autoWalk || !walkForwardStarted || walkAbandoned) return
        val options = mc.options
        if (!walkForwardDone) {
            if (walkTicksRemaining > 0) {
                options.keyUp.isDown = true
                walkTicksRemaining--
            } else {
                KeyState.restore(mc, options.keyUp, false)
                walkForwardDone = true
            }
            return
        }
        val at = self.position()
        val crouchElapsed = if (crouchStartTime > 0) System.currentTimeMillis() - crouchStartTime else 0L
        if (walkBackStarted && !crouchReleased && crouchElapsed < BACK_HOLD_MS) options.keyDown.isDown = true
        if (crouchHeld && !crouchReleased && (!options.toggleCrouch().get() || !options.keyShift.isDown)) {
            options.keyShift.isDown = true
            ownsCrouchToggle = ownsCrouchToggle or options.toggleCrouch().get()
        }
        when {
            !walkBackStarted -> if (at.x in BACK_MIN_X..BACK_MAX_X && inBand(at) && onFloor(at)) {
                walkBackStarted = true
                options.keyDown.isDown = true
            }
            crouchHeld -> if (!crouchReleased) {
                val elapsed = System.currentTimeMillis() - crouchStartTime
                if (elapsed >= BACK_HOLD_MS) KeyState.restore(mc, options.keyDown, false)
                if (elapsed >= CROUCH_HOLD_MS) {
                    releaseCrouch()
                    crouchReleased = true
                }
            }
            inBand(at) && at.y >= FLOOR_MIN_Y -> if (at.x <= CROUCH_X) {
                crouchHeld = true
                crouchStartTime = System.currentTimeMillis()
                if (!options.toggleCrouch().get() || !options.keyShift.isDown) {
                    options.keyShift.isDown = true
                    ownsCrouchToggle = ownsCrouchToggle or options.toggleCrouch().get()
                }
            }
            else -> {
                KeyState.restore(mc, options.keyDown, false)
                walkAbandoned = true
            }
        }
    }

    private fun onFloor(at: Vec3) = at.y in FLOOR_MIN_Y..FLOOR_MAX_Y

    private fun inBand(at: Vec3) = at.z in BAND_MIN_Z..BAND_MAX_Z

    private fun reset() {
        releaseUse()
        serverTicks = 0
        running = false
        releaseFired = false
        releaseNow = false
        pendingNotify = false
        swapTickDelay = -1
        resetWalk()
    }

    private fun resetWalk() {
        if (walkForwardStarted) KeyState.restore(mc, mc.options.keyUp, false)
        if (walkBackStarted) KeyState.restore(mc, mc.options.keyDown, false)
        if (crouchHeld) releaseCrouch()
        walkForwardStarted = false
        walkForwardDone = false
        walkBackStarted = false
        crouchHeld = false
        crouchReleased = false
        walkAbandoned = false
        walkTicksRemaining = 0
        crouchStartTime = 0
        ownsCrouchToggle = false
    }

    private fun releaseCrouch() {
        if (mc.options.toggleCrouch().get()) {
            // with toggle crouch on, pressing again is what lets go
            if (ownsCrouchToggle && mc.options.keyShift.isDown) mc.options.keyShift.isDown = true
            ownsCrouchToggle = false
        } else KeyState.restore(mc, mc.options.keyShift, false)
    }

    private fun releaseUse() {
        if (ownsUse) KeyState.restore(mc, mc.options.keyUse, false)
        ownsUse = false
    }
}
