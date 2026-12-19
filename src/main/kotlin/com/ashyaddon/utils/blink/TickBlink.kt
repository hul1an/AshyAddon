package com.ashyaddon.utils.blink

import com.ashyaddon.events.TickStartEvent
import com.ashyaddon.events.WorldChangeEvent
import com.ashyaddon.features.movement.Timer
import com.ashyaddon.utils.SilentAim
import com.ashyaddon.utils.ashyMessage
import com.odtheking.odin.OdinMod.mc
import com.odtheking.odin.events.core.on
import io.netty.channel.ChannelFutureListener
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap
import net.minecraft.client.player.ClientInput
import net.minecraft.client.player.LocalPlayer
import net.minecraft.core.BlockPos
import net.minecraft.network.Connection
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.common.*
import net.minecraft.network.protocol.game.*
import net.minecraft.network.syncher.EntityDataSerializers
import net.minecraft.tags.BlockTags
import net.minecraft.util.Mth
import net.minecraft.world.effect.MobEffects
import net.minecraft.world.entity.ai.attributes.Attributes
import net.minecraft.world.entity.player.Input
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.PowderSnowBlock
import net.minecraft.world.level.block.SweetBerryBushBlock
import net.minecraft.world.level.block.WebBlock
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.Vec2
import net.minecraft.world.phys.Vec3
import net.minecraft.world.phys.shapes.BooleanOp
import net.minecraft.world.phys.shapes.Shapes
import java.util.IdentityHashMap
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Ashfall's tick blink. While you stand still it swallows the tick end packets, so the server owes you those ticks;
 * a dash runs the player that many extra ticks at once. Pongs are held back as well, because the server's timer
 * check only counts up to the last one it was answered.
 */
object TickBlink {
    const val MAX_TICKS = 26
    private const val TICK_MS = 50L
    private const val CLOCK_DRIFT_MS = 120L
    // a dash this long is refused right after the charge grew or a teleport was accepted
    private const val DEEP_CHARGE = 21
    private const val MAX_HELD_PONGS = 48
    private const val DRAIN_PER_TICK = 5
    private const val STANDING_WAIT_MS = 950L
    private const val HELD_CHANGE_LIMIT_MS = 2500L
    private const val OWN_DIG_MS = 1000L
    private const val BLOCK_HOLD_REACH = 32.0
    private const val SPRINT_BLOCKS_PER_TICK = 0.2806
    private const val STARVATION_MS = 3000L
    private const val LOAD_TIMEOUT_TICKS = 60
    private const val RUN_LIMIT_TICKS = 60
    // vanilla sends a position on its own once the reminder reaches 20
    private const val REMINDER_DUE = 20

    private class HeldPong(val packet: Packet<*>, val heldMs: Long, val seq: Long)
    private class HeldChange(val apply: Runnable, val afterSeq: Long, val arrivedMs: Long, val answersNext: Boolean, val blocks: LongArray, val attributes: Boolean)
    private class HeldWire(val connection: Connection, val packet: Packet<*>, val listener: ChannelFutureListener?, val flush: Boolean, val afterSeq: Long)
    private class RunTick(val actions: List<Packet<*>>, val move: Packet<*>)

    var enabled = false
        private set
    var charge = 0
        private set
    var maxCharge = 20
        set(value) {
            field = value.coerceIn(1, MAX_TICKS)
            charge = min(charge, field)
        }
    var settleTicks = 10
    var cooldownMs = 0
    var rotationDesync = false
    var useRealInput = true
    var forceSprint = true
    var flushBeforeInteractions = false
    var autoStop = true
    var maxBlocks = 0.0
    var groundOnly = false
    var messages = true
    /** Most ticks one dash may use; 0 is all of them. */
    var dashCap = 0

    private var clock = 0L
    private var loaded = false
    private var loadedAt = 0L
    private var flushing = false
    private var replaying = false
    private var settling = false
    private var emittedMove = false
    private var sentMoveThisTick = false
    private var desynced = false
    private var chargeGrewAt = -1L
    private var lastDashMs = 0L
    private var lastPositionMs = 0L

    private val held = ArrayDeque<HeldPong>()
    private val draining = ArrayDeque<HeldPong>()
    private val pongBorn = IdentityHashMap<Packet<*>, Long>()
    private var pongSeq = 0L
    private var wireTickSincePong = false
    private var wireMovedSinceEnd = false
    private var acceptedAt = -1L
    private var closeOnTick = -1L

    // a knockback or teleport can make the held pongs wait until the oldest is old enough to pay for the charge
    private var waitingSince = -1L
    private var waitingNeedMs = 0L
    private var waitingKnockback = false
    private var waitingPosRot = false
    private var waitingStanding = false
    private var stillVelocity = Vec3.ZERO
    private var landingOwed = false
    private var acceptPosRotNext = false
    private val onTheWire = ArrayDeque<HeldWire>()
    private var releasingWire = false

    private val heldChanges = ArrayDeque<HeldChange>()
    private val heldAt = Long2IntOpenHashMap()
    private val ownDigs = Long2LongOpenHashMap()
    private var heldAttributes = 0
    private var applyingChange = false

    private val travel = DoubleArray(40)
    private var travelCursor = 0
    private var lastX = 0.0
    private var lastZ = 0.0
    private var travelPrimed = false

    private var npc = false
    private val runTicks = ArrayList<RunTick>()
    private val runPending = ArrayList<Packet<*>>()
    private var runMove: Packet<*>? = null
    private var runKnockback = false
    private var runHeldTicks = 0
    private var runAcceptPosRot = false

    /** Asked before every tick of a dash, so the secret aura can click on the way. */
    var burstActor: () -> Unit = {}

    init {
        on<TickStartEvent>(priority = 100) { onTickStart() }
        on<WorldChangeEvent> {
            heldChanges.clear()
            heldAt.clear()
            heldAttributes = 0
            ownDigs.clear()
            dropWait()
            reset()
            loaded = false
            loadedAt = clock
        }
    }

    fun serverIsListening() = loaded || clock - loadedAt >= LOAD_TIMEOUT_TICKS

    fun start() {
        enabled = true
    }

    fun stop() {
        if (!enabled) return
        enabled = false
        stopDesync()
    }

    fun settled(): Boolean {
        if (charge < DEEP_CHARGE) return true
        if (waitingSince >= 0) return false
        return (chargeGrewAt < 0 || clock - chargeGrewAt >= settleTicks) && (acceptedAt < 0 || clock - acceptedAt >= settleTicks)
    }

    fun reset() {
        stopDesync()
        answerWaiting(whole = true)
        landingOwed = false
        acceptPosRotNext = false
        releaseChanges(Long.MAX_VALUE)
        held.clear()
        draining.clear()
        pongBorn.clear()
        closeOnTick = -1
        wireTickSincePong = false
        wireMovedSinceEnd = false
        acceptedAt = -1
        chargeGrewAt = -1
        charge = 0
        clearRun()
        runAcceptPosRot = false
        sentMoveThisTick = false
        lastPositionMs = 0
        travel.fill(0.0)
        travelPrimed = false
    }

    fun sayUsed(used: Int, remaining: Int) {
        if (messages && used > 0) ashyMessage("§f$used §d${if (used == 1) "tick" else "ticks"} used §f($remaining §dremaining§f)")
    }

    private fun onTickStart() {
        clock++
        sentMoveThisTick = false
        sampleTravel()
        runBackstops()
        starvationGuard()
        answerWhenOfAge()
        drainHeld()
        ageHeld()
        if (heldChanges.isNotEmpty() && now() - heldChanges.first().arrivedMs >= HELD_CHANGE_LIMIT_MS) releaseChanges(Long.MAX_VALUE)
        if (charge <= 0 && held.isNotEmpty()) {
            draining.addAll(held)
            held.clear()
        }
        updateDesync()
    }

    @JvmStatic
    fun onFrame() {
        answerWhenOfAge()
        ageHeld()
    }

    private fun now() = System.currentTimeMillis()

    private fun sampleTravel() {
        val self = mc.player ?: return run { travelPrimed = false }
        if (travelPrimed) {
            travel[travelCursor] = hypot(self.x - lastX, self.z - lastZ)
            travelCursor = (travelCursor + 1) % travel.size
        }
        lastX = self.x
        lastZ = self.z
        travelPrimed = true
    }

    private fun perTickTravel() = max(SPRINT_BLOCKS_PER_TICK, travel.max())

    private fun starvationGuard() {
        if (charge <= 0 || replaying || mc.player == null) return
        if (lastPositionMs != 0L && now() - lastPositionMs > STARVATION_MS) settle()
        else if (lastPositionMs != 0L) return
        lastPositionMs = now()
    }

    // held pongs

    private fun holdMs(): Long {
        val window = maxCharge.coerceIn(1, 20) * TICK_MS
        return min(window, max(maxCharge * TICK_MS - CLOCK_DRIFT_MS + TICK_MS, 950L))
    }

    private fun oldestOwed() = draining.firstOrNull() ?: held.firstOrNull()

    private fun nothingOwed() = held.isEmpty() && draining.isEmpty()

    private fun ageHeld() {
        if (held.isEmpty() || draining.isNotEmpty() || waitingSince >= 0) return
        while (held.isNotEmpty() && now() - held.first().heldMs >= holdMs()) answerInTurn(held.removeFirst())
    }

    private fun drainHeld() {
        if (waitingSince >= 0) return
        var sent = 0
        while (sent++ < DRAIN_PER_TICK && draining.isNotEmpty()) answerInTurn(draining.removeFirst())
    }

    private fun answerInTurn(pong: HeldPong) {
        sendNow(pong.packet)
        if (releaseChanges(pong.seq) != 0) (draining.removeFirstOrNull() ?: held.removeFirstOrNull())?.let { answerInTurn(it) }
    }

    private fun answerThrough(seq: Long) {
        for (queue in listOf(draining, held)) while (queue.isNotEmpty() && queue.first().seq <= seq) {
            val pong = queue.removeFirst()
            sendRaw(pong.packet)
            releaseChanges(pong.seq)
        }
    }

    private fun flushHeld() {
        if (!nothingOwed()) whileFlushing {
            sendWireInTurn()
            answerThrough(Long.MAX_VALUE)
            releaseChanges(Long.MAX_VALUE)
        }
        endWait()
    }

    private inline fun whileFlushing(block: () -> Unit) {
        val was = flushing
        flushing = true
        try {
            block()
        } finally {
            flushing = was
        }
    }

    private fun sendNow(packet: Packet<*>) = whileFlushing { sendRaw(packet) }

    private fun sendRaw(packet: Packet<*>) {
        mc.player?.connection?.connection?.send(packet)
    }

    private fun queueBehind(packet: Packet<*>): Boolean {
        if (draining.isEmpty() && (held.isEmpty() || !enabled)) return false
        (if (held.isEmpty()) draining else held).addLast(HeldPong(packet, now(), ++pongSeq))
        return true
    }

    // waiting on a knockback or teleport

    private fun standsStill(): Boolean {
        val self = mc.player ?: return false
        val resting = self.deltaMovement.y <= 0.0 && !self.level().noCollision(self, self.boundingBox.move(0.0, -0.001, 0.0))
        return !steers(self.input.keyPresses) && (self.onGround() || resting) && self.deltaMovement.horizontalDistanceSqr() < 1.0E-5
    }

    private fun steers(keys: Input) = keys.forward() || keys.backward() || keys.left() || keys.right() || keys.jump()

    private fun waitForOldest(teleport: Boolean): Boolean {
        val self = mc.player
        if (waitingSince < 0) {
            val oldest = oldestOwed() ?: return false
            if (replaying || !mc.isSameThread) return false
            val standing = teleport && standsStill()
            val need = charge * TICK_MS - CLOCK_DRIFT_MS
            val wait = if (wireTickSincePong && charge > 0) need - (now() - oldest.heldMs) else 0L
            if (wait <= 0 || wait > (if (standing) STANDING_WAIT_MS else TICK_MS)) return false
            waitingSince = now()
            waitingNeedMs = need
            waitingStanding = standing
            if (standing) self?.positionReminder = 0
        }
        if (teleport && waitingStanding && self != null) stillVelocity = self.deltaMovement
        return true
    }

    private fun answerWhenOfAge() {
        if (waitingSince < 0) return
        val oldest = oldestOwed()
        val longest = if (waitingStanding) STANDING_WAIT_MS + TICK_MS else TICK_MS * 2
        if (oldest == null || now() - oldest.heldMs >= waitingNeedMs || now() - waitingSince >= longest) answerWaiting()
    }

    private fun answerWaiting(whole: Boolean = false) {
        if (waitingSince < 0) return
        if (whole || waitingKnockback || onTheWire.isEmpty()) return flushHeld()
        whileFlushing { sendWireInTurn() }
        endWait()
    }

    private fun endWait() {
        if (waitingSince < 0 && onTheWire.isEmpty()) return
        waitingSince = -1
        waitingPosRot = false
        waitingStanding = false
        if (waitingKnockback) {
            waitingKnockback = false
            closeOnTick = clock
        }
        sendWireInTurn()
        if (landingOwed) primePosition()
    }

    private fun dropWait() {
        waitingSince = -1
        waitingPosRot = false
        waitingStanding = false
        waitingKnockback = false
        landingOwed = false
        acceptPosRotNext = false
        onTheWire.clear()
    }

    private fun sendWireInTurn() {
        val was = releasingWire
        releasingWire = true
        try {
            while (onTheWire.isNotEmpty()) {
                val next = onTheWire.removeFirst()
                answerThrough(next.afterSeq)
                next.connection.sendPacket(next.packet, next.listener, next.flush)
            }
        } finally {
            releasingWire = was
        }
    }

    /** While the pongs wait, the teleport accept and its position wait behind them. */
    private fun holdAtTheWire(connection: Connection, packet: Packet<*>, listener: ChannelFutureListener?, flush: Boolean): Boolean {
        if (waitingSince < 0 || releasingWire || !mc.isSameThread) return false
        val posRot = waitingPosRot && packet is ServerboundMovePlayerPacket.PosRot
        if (packet !is ServerboundAcceptTeleportationPacket && !posRot) return false
        if (posRot) waitingPosRot = false
        onTheWire.addLast(HeldWire(connection, packet, listener, flush, pongSeq))
        return true
    }

    /** Keeps the player where they stand while a teleport's accept waits. */
    @JvmStatic
    fun holdsTravel(player: LocalPlayer): Boolean {
        if (waitingSince < 0 || !waitingStanding || waitingKnockback || steers(player.input.keyPresses)) return false
        player.deltaMovement = stillVelocity
        return true
    }

    /** The pongs the server sent before a hit have to be answered before the hit shows in our movement. */
    @JvmStatic
    fun beforeKnockback() {
        if (npc && runHolding()) runKnockback = true
        if (nothingOwed()) return
        if (waitForOldest(false)) waitingKnockback = true
        else {
            flushHeld()
            closeOnTick = clock
        }
    }

    private fun passesAWait(packet: Packet<*>) = packet is ServerboundKeepAlivePacket || packet is ServerboundContainerClickPacket ||
        packet is ServerboundContainerClosePacket || packet is ServerboundContainerButtonClickPacket || packet is ServerboundContainerSlotStateChangedPacket ||
        packet is ServerboundSetCarriedItemPacket || packet is ServerboundChunkBatchReceivedPacket || packet is ServerboundCustomPayloadPacket ||
        packet is ServerboundClientInformationPacket || packet is ServerboundChatPacket || packet is ServerboundChatCommandPacket ||
        packet is ServerboundChatCommandSignedPacket || packet is ServerboundChatAckPacket || packet is ServerboundChatSessionUpdatePacket ||
        packet is ServerboundCommandSuggestionPacket || packet is ServerboundSeenAdvancementsPacket || packet is ServerboundResourcePackPacket

    // changes to how the player moves, applied only once the pong ahead of them is answered

    private val MOVING_ATTRIBUTES = setOf(
        Attributes.MOVEMENT_SPEED, Attributes.JUMP_STRENGTH, Attributes.GRAVITY, Attributes.STEP_HEIGHT, Attributes.SCALE, Attributes.SNEAKING_SPEED,
        Attributes.MOVEMENT_EFFICIENCY, Attributes.WATER_MOVEMENT_EFFICIENCY, Attributes.FRICTION_MODIFIER, Attributes.AIR_DRAG_MODIFIER, Attributes.BOUNCINESS
    )
    private val MOVING_EFFECTS = setOf(
        MobEffects.SPEED, MobEffects.SLOWNESS, MobEffects.JUMP_BOOST, MobEffects.LEVITATION, MobEffects.SLOW_FALLING, MobEffects.DOLPHINS_GRACE, MobEffects.WEAVING
    )
    // entity data ids: shared flags (sneak, sprint, glide), no gravity, pose, freezing, item use
    private val MOVING_DATA = setOf(0, 5, 6, 7, 8)

    private fun holdChange(apply: Runnable, answersNext: Boolean, blocks: LongArray = LongArray(0), attributes: Boolean = false): Boolean {
        blocks.forEach { heldAt.addTo(it, 1) }
        if (attributes) heldAttributes++
        heldChanges.addLast(HeldChange(apply, pongSeq, now(), answersNext, blocks, attributes))
        return true
    }

    private fun holdsChanges() = !applyingChange && mc.player != null && (!nothingOwed() || heldChanges.isNotEmpty())

    @JvmStatic
    fun holdAttributes(packet: ClientboundUpdateAttributesPacket, apply: Runnable): Boolean {
        if (!holdsChanges() || packet.entityId != mc.player?.id) return false
        if (heldAttributes == 0 && packet.values.none { it.attribute() in MOVING_ATTRIBUTES }) return false
        return holdChange(apply, true, attributes = true)
    }

    @JvmStatic
    fun holdEffect(packet: ClientboundUpdateMobEffectPacket, apply: Runnable) =
        holdsChanges() && packet.entityId == mc.player?.id && packet.effect in MOVING_EFFECTS && holdChange(apply, true)

    @JvmStatic
    fun holdEffect(packet: ClientboundRemoveMobEffectPacket, apply: Runnable) =
        holdsChanges() && packet.entityId() == mc.player?.id && packet.effect() in MOVING_EFFECTS && holdChange(apply, true)

    @JvmStatic
    fun holdAbilities(apply: Runnable) = holdsChanges() && holdChange(apply, true)

    @JvmStatic
    fun holdBlock(packet: ClientboundBlockUpdatePacket, apply: Runnable): Boolean {
        if (!holdsChanges() || !holdsBlock(packet.pos, packet.blockState)) return false
        return holdChange(apply, false, longArrayOf(packet.pos.asLong()))
    }

    @JvmStatic
    fun holdBlocks(packet: ClientboundSectionBlocksUpdatePacket, apply: Runnable): Boolean {
        if (!holdsChanges()) return false
        val touched = ArrayList<Long>()
        var hold = false
        packet.runUpdates { pos, state ->
            touched.add(pos.asLong())
            hold = hold || holdsBlock(pos, state)
        }
        return hold && holdChange(apply, false, touched.toLongArray())
    }

    /** Holds only the values that move the player; the rest of the packet is handed to [handle] now. */
    @JvmStatic
    fun holdOwnData(packet: ClientboundSetEntityDataPacket, handle: (ClientboundSetEntityDataPacket) -> Unit): Boolean {
        if (!holdsChanges() || packet.id() != mc.player?.id) return false
        val (moving, rest) = packet.packedItems().partition { it.id() in MOVING_DATA }
        if (moving.isEmpty()) return false
        // the pose is worked out by the client again by the time this applies
        val late = ClientboundSetEntityDataPacket(packet.id(), moving.filter { it.serializer() != EntityDataSerializers.POSE })
        holdChange({ handle(late) }, false)
        if (rest.isNotEmpty()) {
            applyingChange = true
            try {
                handle(ClientboundSetEntityDataPacket(packet.id(), rest))
            } finally {
                applyingChange = false
            }
        }
        return true
    }

    private fun holdsBlock(pos: BlockPos, after: BlockState): Boolean {
        val self = mc.player ?: return false
        val at = pos.asLong()
        if (heldAt.containsKey(at)) return true
        if (ownDigs.containsKey(at) && now() - ownDigs.get(at) < OWN_DIG_MS) return false
        val near = abs(pos.x + 0.5 - self.x) < BLOCK_HOLD_REACH && abs(pos.y + 0.5 - self.y) < BLOCK_HOLD_REACH && abs(pos.z + 0.5 - self.z) < BLOCK_HOLD_REACH
        return near && movesThePlayer(pos, after)
    }

    private fun movesThePlayer(pos: BlockPos, after: BlockState): Boolean {
        val level = mc.level ?: return false
        val before = level.getBlockState(pos)
        if (before == after) return false
        if (before.fluidState != after.fluidState) return true
        if (Shapes.joinIsNotEmpty(before.getCollisionShape(level, pos), after.getCollisionShape(level, pos), BooleanOp.NOT_SAME)) return true
        val was = before.block
        val now = after.block
        return was != now && (was.friction != now.friction || was.speedFactor != now.speedFactor || was.jumpFactor != now.jumpFactor ||
            before.`is`(BlockTags.CLIMBABLE) != after.`is`(BlockTags.CLIMBABLE) || sticks(was) != sticks(now))
    }

    private fun sticks(block: Block) = block is WebBlock || block is SweetBerryBushBlock || block is PowderSnowBlock

    private fun releaseChanges(seq: Long): Int {
        var answering = 0
        while (heldChanges.isNotEmpty() && heldChanges.first().afterSeq <= seq) {
            val change = heldChanges.removeFirst()
            for (at in change.blocks) if (heldAt.addTo(at, -1) <= 1) heldAt.remove(at)
            if (change.attributes) heldAttributes--
            val was = applyingChange
            applyingChange = true
            try {
                change.apply.run()
            } finally {
                applyingChange = was
            }
            if (change.answersNext) answering++
        }
        return answering
    }

    // outgoing packets

    /** True when the packet is kept back. */
    @JvmStatic
    fun onSend(connection: Connection, packet: Packet<*>, listener: ChannelFutureListener?, flush: Boolean): Boolean {
        if (mc.player == null) return false
        if (swallows(packet) || holdAtTheWire(connection, packet, listener, flush)) return true
        onWire(packet)
        return false
    }

    private fun swallows(packet: Packet<*>): Boolean {
        val posRot = packet is ServerboundMovePlayerPacket.PosRot
        if (posRot || packet is ServerboundMovePlayerPacket.Pos) {
            lastPositionMs = now()
            if (posRot && acceptPosRotNext) acceptPosRotNext = false else landingOwed = false
        }
        if (packet is ServerboundPongPacket) {
            if (pongBorn.size > 256) pongBorn.clear()
            pongBorn.putIfAbsent(packet, now())
        }
        if (replaying && packet is ServerboundMovePlayerPacket) emittedMove = true
        if (waitingSince >= 0 && !flushing && packet !is ServerboundPongPacket && mc.isSameThread) {
            if (packet is ServerboundClientTickEndPacket) {
                holdReminder()
                sentMoveThisTick = false
                return false
            }
            if (packet !is ServerboundAcceptTeleportationPacket && !(waitingPosRot && posRot) && !passesAWait(packet)) answerWaiting()
        }
        return decide(packet)
    }

    private fun decide(packet: Packet<*>): Boolean {
        val self = mc.player ?: return false
        if (flushing) return false
        if (packet is ServerboundAcceptTeleportationPacket) {
            acceptPosRotNext = true
            if (!nothingOwed()) {
                if (waitForOldest(true)) waitingPosRot = true else flushHeld()
            }
            val moved = Mth.lengthSquared(self.x - self.xLast, self.y - self.yLast, self.z - self.zLast) > Mth.square(2.0E-4)
            if (moved && enabled && !replaying) landingOwed = true
            if (landingOwed && !(waitingSince >= 0 && waitingStanding)) primePosition()
            if (npc) {
                if (runHolding()) dropRun()
                runAcceptPosRot = true
            }
            return false
        }
        if (!enabled || !serverIsListening()) return packet is ServerboundPongPacket && queueBehind(packet)
        if (packet is ServerboundPongPacket && closeOnTick >= 0) {
            val closes = closeOnTick == clock && nothingOwed() && !wireTickSincePong
            closeOnTick = -1
            if (closes) return false
        }
        if (packet is ServerboundPongPacket && charge > 0) {
            holdPong(packet)
            return true
        }
        if (npc) return decideRun(packet)
        if (flushBeforeInteractions && (packet is ServerboundInteractPacket || packet is ServerboundUseItemOnPacket || packet is ServerboundUseItemPacket)) {
            settle()
            return false
        }
        if (packet is ServerboundPongPacket && queueBehind(packet)) return true
        if (charge >= maxCharge) return false
        if (packet is ServerboundClientTickEndPacket) {
            if (sentMoveThisTick || wireMovedSinceEnd) {
                sentMoveThisTick = false
                return false
            }
            holdReminder()
            charge++
            chargeGrewAt = clock
            // once full the silence has to end, so the next tick sends a position
            if (charge >= maxCharge) primePosition()
            return true
        }
        if (packet is ServerboundMovePlayerPacket || packet is ServerboundPlayerInputPacket) sentMoveThisTick = true
        return false
    }

    private fun holdPong(packet: Packet<*>) {
        held.addLast(HeldPong(packet, now(), ++pongSeq))
        fun overdue() = held.isNotEmpty() && (held.size > MAX_HELD_PONGS || now() - held.first().heldMs >= holdMs())
        if (waitingSince >= 0 && overdue()) answerWaiting()
        while (overdue()) {
            val oldest = held.removeFirst()
            if (draining.isEmpty()) answerInTurn(oldest) else draining.addLast(oldest)
        }
    }

    private fun onWire(packet: Packet<*>) {
        when (packet) {
            is ServerboundPlayerLoadedPacket -> loaded = true
            is ServerboundMovePlayerPacket -> {
                wireTickSincePong = true
                wireMovedSinceEnd = true
            }
            is ServerboundAcceptTeleportationPacket -> acceptedAt = clock
            is ServerboundClientTickEndPacket -> {
                if (!wireMovedSinceEnd) wireTickSincePong = true
                wireMovedSinceEnd = false
            }
            is ServerboundPlayerActionPacket -> when (packet.action) {
                ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK, ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK,
                ServerboundPlayerActionPacket.Action.ABORT_DESTROY_BLOCK -> noteOwnDig(packet.pos)
                else -> {}
            }
            is ServerboundPongPacket -> {
                val born = pongBorn.remove(packet)
                if (wireTickSincePong && born != null) clampCharge(now() - born)
                wireTickSincePong = false
            }
        }
    }

    private fun noteOwnDig(pos: BlockPos) {
        if (ownDigs.size >= 64) ownDigs.long2LongEntrySet().removeIf { now() - it.longValue >= OWN_DIG_MS }
        ownDigs.put(pos.asLong(), now())
    }

    /** The server's timer only pays back to the last pong it got, so a young answer cuts the charge down to its age. */
    private fun clampCharge(ageMs: Long) {
        if (charge <= 0 || replaying || ageMs >= 1000) return
        charge = min(charge, ((ageMs + CLOCK_DRIFT_MS) / TICK_MS).toInt())
        if (charge == 0) chargeGrewAt = -1
    }

    // the dash

    private fun cooldownLeft() = if (cooldownMs > 0 && lastDashMs != 0L) max(0L, cooldownMs - (now() - lastDashMs)) else 0L

    /** Spends the charge in the direction you're walking, or straight ahead. */
    fun dash(): Int {
        val self = mc.player ?: return 0
        if (npc && runHolding()) return releaseRun()
        if (groundOnly && !self.onGround()) return 0
        val keys = self.input.keyPresses
        val steering = keys.forward() || keys.backward() || keys.left() || keys.right()
        val input = if (useRealInput && steering) Input(
            keys.forward(), keys.backward(), keys.left(), keys.right(), keys.jump() && !groundOnly, keys.shift(), forceSprint && keys.forward() || keys.sprint()
        ) else Input(true, false, false, false, false, false, forceSprint || self.isSprinting)
        return replay(input)
    }

    /** Pays the owed ticks back standing still. */
    fun settle() {
        if (npc && runHolding() && mc.isSameThread) {
            releaseRun()
            return
        }
        if (charge <= 0) {
            flushHeld()
            stopDesync()
            return
        }
        settling = true
        try {
            replay(Input.EMPTY)
        } finally {
            settling = false
        }
    }

    private fun allowedTicks(moving: Boolean): Int {
        var ticks = if (dashCap > 0) min(charge, dashCap) else charge
        if (!moving) return ticks
        if (Timer.multiplier() > 1f) return 0
        if (maxBlocks > 0.0) ticks = min(ticks, floor(maxBlocks / perTickTravel()).toInt())
        return ticks
    }

    private fun replay(input: Input): Int {
        val player = mc.player ?: return 0
        val connection = mc.connection ?: return 0
        if (!mc.isSameThread || replaying) return 0
        if (charge <= 0) {
            flushHeld()
            return 0
        }
        if (!settling && cooldownLeft() > 0 || PacketBlink.holding()) return 0
        answerWaiting()
        val ticks = allowedTicks(steers(input))
        if (ticks <= 0) return 0
        stopDesync()
        val queued = draining + held
        draining.clear()
        held.clear()

        val realInput = player.input
        val dashInput = DashInput(realInput)
        player.input = dashInput
        var replayed = 0
        flushing = true
        replaying = true
        try {
            for (tick in 0 until ticks) {
                applyInput(player, dashInput, input)
                player.yRotO = player.yRot
                player.xRotO = player.xRot
                if (settling) primePosition() else burstActor()
                emittedMove = false
                val x = player.x
                val z = player.z
                player.tick()
                player.sendChanges()
                charge--
                if (emittedMove) {
                    connection.send(ServerboundClientTickEndPacket.INSTANCE)
                    replayed++
                }
                // ran into something: the rest of the dash would go nowhere
                if (!emittedMove || !settling && hypot(player.x - x, player.z - z) < 0.001) break
            }
            for (pong in queued) {
                sendRaw(pong.packet)
                releaseChanges(pong.seq)
            }
        } finally {
            flushing = false
            replaying = false
            realInput.keyPresses = dashInput.keyPresses
            realInput.moveVector = dashInput.moveVector
            player.input = realInput
        }
        travelPrimed = false
        if (settling) return replayed
        lastDashMs = now()
        sayUsed(replayed, charge)
        if (autoStop) stop()
        return replayed
    }

    private fun applyInput(player: LocalPlayer, dash: DashInput, input: Input) {
        val vector = Vec2(impulse(input.left(), input.right()), impulse(input.forward(), input.backward())).normalized()
        // sneaking ends a tick after the key does, and the server won't take a sprint before that
        val sprint = input.sprint() && vector.y > 0f && (player.isSprinting || !dash.keyPresses.shift())
        dash.queue(input, vector)
        player.isSprinting = sprint
    }

    private fun impulse(positive: Boolean, negative: Boolean) = if (positive == negative) 0f else if (positive) 1f else -1f

    internal class DashInput(real: ClientInput) : ClientInput() {
        private var next: Input? = null
        private var nextVector = Vec2.ZERO

        init {
            keyPresses = real.keyPresses
            moveVector = real.moveVector
        }

        fun queue(input: Input, vector: Vec2) {
            next = input
            nextVector = vector
        }

        override fun tick() {
            keyPresses = next ?: return
            moveVector = nextVector
        }
    }

    private fun holdReminder() {
        val self = mc.player ?: return
        if (self.positionReminder > 0) self.positionReminder--
    }

    private fun primePosition() {
        mc.player?.positionReminder = REMINDER_DUE
    }

    private fun updateDesync() {
        val self = mc.player
        val standing = waitingSince >= 0 && waitingStanding
        if (self == null || !enabled || !rotationDesync || charge >= maxCharge && !standing) return stopDesync()
        val keys = self.input.keyPresses
        if (keys.forward() || keys.backward() || keys.left() || keys.right()) return stopDesync()
        if (!desynced && !standing) desynced = SilentAim.setYielding(self.yRot, self.xRot, this)
        else if (standing || !SilentAim.heldBy(this)) desynced = SilentAim.setYielding(self.yRotLast, self.xRotLast, this)
    }

    private fun stopDesync() {
        if (!desynced) return
        SilentAim.release(this)
        desynced = false
    }

    // Npc mode: the run itself is held, tick by tick, and sent in one go

    fun setNpc(on: Boolean) {
        if (npc == on) return
        if (npc && runHolding()) {
            releaseRun()
            if (runHolding()) return
        }
        npc = on
    }

    fun runLength() = runTicks.size

    fun runHolding() = runTicks.isNotEmpty() || runMove != null || runPending.isNotEmpty()

    private fun holdsForRun(packet: Packet<*>) = packet is ServerboundUseItemOnPacket || packet is ServerboundUseItemPacket || packet is ServerboundInteractPacket ||
        packet is ServerboundAttackPacket || packet is ServerboundPunchPacket || packet is ServerboundPlayerActionPacket || packet is ServerboundPlayerCommandPacket ||
        packet is ServerboundPlayerInputPacket || packet is ServerboundSetCarriedItemPacket || packet is ServerboundPickItemFromBlockPacket ||
        packet is ServerboundPickItemFromEntityPacket

    private fun decideRun(packet: Packet<*>): Boolean {
        if (packet is ServerboundPongPacket) return queueBehind(packet)
        if (runAcceptPosRot && packet is ServerboundMovePlayerPacket.PosRot) {
            runAcceptPosRot = false
            return false
        }
        if (wireMovedSinceEnd) return false
        if (packet is ServerboundMovePlayerPacket) {
            runMove = packet
            sentMoveThisTick = true
            return true
        }
        if (packet is ServerboundClientTickEndPacket) {
            holdReminder()
            val move = runMove ?: return false
            runTicks.add(RunTick(runPending.toList(), move))
            runPending.clear()
            runMove = null
            sentMoveThisTick = false
            charge++
            chargeGrewAt = clock
            return true
        }
        return holdsForRun(packet) && runPending.add(packet)
    }

    fun releaseRun(): Int {
        val connection = mc.connection ?: return 0
        if (mc.player == null || !mc.isSameThread || replaying || flushing) return 0
        if (!runHolding()) {
            flushHeld()
            return 0
        }
        if (cooldownLeft() > 0 || PacketBlink.holding()) return 0
        answerWaiting()
        val queued = draining + held
        draining.clear()
        held.clear()
        var sent = 0
        flushing = true
        try {
            runTicks.forEachIndexed { index, tick ->
                tick.actions.forEach { sendRaw(it) }
                if (index == runTicks.lastIndex) sendPending()
                sendRaw(tick.move)
                connection.send(ServerboundClientTickEndPacket.INSTANCE)
                sent++
            }
            for (pong in queued) {
                sendRaw(pong.packet)
                releaseChanges(pong.seq)
            }
            sendPending()
            runMove?.let {
                sendRaw(it)
                sentMoveThisTick = true
            }
        } finally {
            flushing = false
            clearRun()
        }
        charge = 0
        lastDashMs = now()
        sayUsed(sent, 0)
        travelPrimed = false
        return sent
    }

    private fun sendPending() {
        runPending.forEach { sendRaw(it) }
        runPending.clear()
    }

    private fun clearRun() {
        runTicks.clear()
        runPending.clear()
        runMove = null
        runKnockback = false
        runHeldTicks = 0
    }

    private fun dropRun() {
        val lost = runTicks.size
        clearRun()
        runAcceptPosRot = false
        charge = 0
        flushHeld()
        if (lost > 0 && messages) ashyMessage("Blink let go of your walk, the server moved you.")
    }

    private fun runBackstops() {
        if (!npc || !runHolding()) {
            runKnockback = false
            runHeldTicks = 0
        } else if (runKnockback) {
            runKnockback = false
            if (messages) ashyMessage("Blink let go, you were hit.")
            releaseRun()
        } else if (++runHeldTicks >= RUN_LIMIT_TICKS) releaseRun()
    }
}
