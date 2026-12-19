package com.ashyaddon.features.dungeon

import com.ashyaddon.Categories
import com.ashyaddon.events.MotionEvent
import com.ashyaddon.events.OverlayRenderEvent
import com.ashyaddon.events.TickStartEvent
import com.ashyaddon.events.WorldChangeEvent
import com.ashyaddon.utils.*
import com.ashyaddon.utils.blink.TickBlink
import com.odtheking.odin.clickgui.settings.RenderableSetting.Companion.withDependency
import com.odtheking.odin.clickgui.settings.impl.BooleanSetting
import com.odtheking.odin.clickgui.settings.impl.ColorSetting
import com.odtheking.odin.clickgui.settings.impl.NumberSetting
import com.odtheking.odin.clickgui.settings.impl.SelectorSetting
import com.odtheking.odin.clickgui.settings.impl.StringSetting
import com.odtheking.odin.events.MessageEvent
import com.odtheking.odin.events.RenderExtractEvent
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Module
import com.odtheking.odin.features.impl.dungeon.map.DungeonScan
import com.odtheking.odin.features.impl.dungeon.map.tile.RoomType
import com.odtheking.odin.utils.Color
import com.odtheking.odin.utils.ServerUtils
import com.odtheking.odin.utils.noControlCodes
import com.odtheking.odin.utils.render.BoxStyle
import com.odtheking.odin.utils.render.drawStyledBox
import com.odtheking.odin.utils.render.drawWireFrameBox
import com.odtheking.odin.utils.render.roundedOutline
import com.odtheking.odin.utils.skyblock.dungeon.DungeonUtils
import com.odtheking.odin.utils.skyblock.dungeon.M7Phases
import kotlin.math.*
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.player.LocalPlayer
import net.minecraft.core.BlockPos
import net.minecraft.network.protocol.game.ServerboundPunchPacket
import net.minecraft.sounds.SoundEvents
import net.minecraft.util.Mth
import net.minecraft.world.InteractionHand
import net.minecraft.world.entity.boss.enderdragon.EndCrystal
import net.minecraft.world.item.component.SwingAnimation
import net.minecraft.world.level.ClipContext
import net.minecraft.world.level.block.*
import net.minecraft.world.level.block.entity.SkullBlockEntity
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.EntityHitResult
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import net.minecraft.world.phys.shapes.Shapes

object SecretAura : Module(
    name = "(A) Secret Aura",
    category = Categories.ASHY_DUNGEON,
    description = "Clicks chests, levers and essence heads for you in dungeons, all around you or only near your crosshair."
) {
    private enum class Mode(private val label: String) {
        NEARBY("Nearby"), FOV("FOV"), TRIGGERBOT("Triggerbot");
        override fun toString() = label
    }

    private val mode by SelectorSetting("Targeting", Mode.NEARBY, desc = "Nearby grabs anything in reach. FOV only grabs what's near your crosshair; at width 0 only what your crosshair is on. Triggerbot clicks the secret your crosshair is on.")
    private val showClick by BooleanSetting("Hand Feedback", true, desc = "Shows your hand swing when it clicks something.")
    private val rotate by BooleanSetting("Rotate", true, desc = "Turns your aim to each secret for a moment before clicking it, without moving your camera. Off, it clicks without turning.").withDependency { mode != Mode.TRIGGERBOT }
    private val clickDelay by NumberSetting("Click Delay", 200, 0..1000, 1, desc = "How long it waits between clicks.", unit = "ms").withDependency { mode != Mode.TRIGGERBOT }
    private val triggerDelay by NumberSetting("Trigger Delay", 50, 10..1000, 1, desc = "How long your crosshair has to rest on a secret before it clicks it.", unit = "ms").withDependency { mode == Mode.TRIGGERBOT }
    private val inBlinks by BooleanSetting("Click In Blinks", false, desc = "Grabs the secret you're blinking at while the blink is still running, so you don't have to stop on top of it.")
    private val doors by BooleanSetting("Unlock Doors", false, desc = "Uses a carried key on the nearest matching dungeon door.")
    private val faceDoor by BooleanSetting("Turn After Unlock", false, desc = "Faces the doorway after using its key.").withDependency { doors && mode == Mode.NEARBY }
    private val range by NumberSetting("Interact Reach", 5.0, 4.5..6.0, 0.1, desc = "Maximum distance for chests and levers.", unit = "m").withDependency { mode != Mode.FOV }
    private val skullRange by NumberSetting("Head Reach", 4.0, 3.5..5.0, 0.1, desc = "Maximum distance for essence heads.", unit = "m").withDependency { mode != Mode.FOV }
    private val bossRange by NumberSetting("Boss Reach", 4.0, 3.5..6.0, 0.1, desc = "Maximum reach inside a boss arena.", unit = "m").withDependency { mode != Mode.FOV }
    private val fovRange by NumberSetting("FOV Interact Reach", 5.0, 3.0..6.0, 0.1, desc = "Maximum distance for chests and levers.", unit = "m").withDependency { mode == Mode.FOV }
    private val fovSkullRange by NumberSetting("FOV Head Reach", 4.0, 3.0..5.0, 0.1, desc = "Maximum distance for essence heads.", unit = "m").withDependency { mode == Mode.FOV }
    private val fovBossRange by NumberSetting("FOV Boss Reach", 4.0, 3.0..6.0, 0.1, desc = "Maximum reach inside a boss arena.", unit = "m").withDependency { mode == Mode.FOV }
    private val item by StringSetting("Safe Held Item", "Dungeonbreaker", 64, desc = "Item to hold while it clicks. Part of the name is enough.", placeholder = "")
    private val once by BooleanSetting("Single Attempt", false, desc = "Clicks each secret only once until you toggle the module. Off, it keeps clicking them.")
    private val bossOnly by BooleanSetting("Boss Secrets Only", false, desc = "Only grabs secrets in boss arenas. Doors still get opened.")
    private val crystals by BooleanSetting("Energy Crystals", false, desc = "Also picks up the Energy Crystals during Maxor on floor 7.")
    private val fov by NumberSetting("Reticle Width", 60.0, 0.0..180.0, 1.0, desc = "How wide the area around your crosshair is. At 0 it only clicks the secret your crosshair is on.", unit = "°").withDependency { mode == Mode.FOV }
    private val onlyVisible by BooleanSetting("Require Secret View", false, desc = "Ignores secrets hidden behind solid blocks.").withDependency { mode == Mode.FOV }
    private val breakInWay by BooleanSetting("Break Blocks In The Way", false, desc = "Breaks the blocks hiding a secret with your Dungeonbreaker, so it can be clicked.").withDependency { mode == Mode.FOV && onlyVisible }
    private val digDelay by NumberSetting("Dig Start Delay", 250, 0..2000, 10, desc = "How long it waits before it starts breaking towards a hidden secret. Later blocks don't wait.", unit = "ms").withDependency { mode == Mode.FOV && onlyVisible && breakInWay }
    private val drawCircle by BooleanSetting("Show Reticle Boundary", true, desc = "Draws the reticle circle around your crosshair.").withDependency { mode == Mode.FOV }
    private val circleColour by ColorSetting("Reticle Color", Color(-1062010881), true, desc = "Colour of that circle.").withDependency { mode == Mode.FOV && drawCircle }

    private const val UNANSWERED_RETRY_MS = 3000L
    private const val TICK_NANOS = 50_000_000L
    private const val AIM_TIMEOUT_TICKS = 10
    private const val VERDICT_WINDOW_MS = 600L
    private const val DOOR_Y = 69
    private const val BREAKER = "Dungeonbreaker"
    private const val CRYSTAL_ITEM = "Energy Crystal"
    private const val PLACED_CRYSTAL_Y = 224.375
    private const val CRYSTAL_SHOW_RANGE = 16.0
    private const val HEADING_PARTS = 8
    private const val LAND_MARGIN = 0.05
    private val BOX_COLOUR = Color(-2135752705)
    private val BLACKLISTED_ROOMS = setOf("Water Board", "Three Weirdos")
    private val SPENT_LINES = listOf("This chest has already been searched", "This lever has already been used", "That chest is already open")
    // wither essence and redstone key heads
    private val SECRET_HEADS = setOf("2865274b-3097-394e-8149-ec629c72d850", "e0f3e929-869e-3dca-9504-54c666ee6f23", "fed95410-aba1-39df-9b95-1d4f361eb66e")

    private class Recent(val pos: BlockPos, val at: Long)

    private val lastClicked = HashMap<BlockPos, Long>()
    private val clickedBlocks = LinkedHashMap<BlockPos, Long>()
    private val recent = ArrayList<Recent>()
    private var lastDue = 0L

    private var aimed: BlockPos? = null
    private var aimOnWire = false
    private var releaseOnMotion = false
    private var aimTicks = 0

    private var lookTarget: Any? = null
    private var lookSince = 0L
    private var firedOn: Any? = null

    private val lightsFlipped = HashSet<BlockPos>()
    private var lightsRun = 0
    private var crystalBoxes = emptyList<EndCrystal>()

    private var hiddenTarget: BlockPos? = null
    private var digSecret: BlockPos? = null
    private var digWantedAt = 0L
    private var digStarted = false
    private var digHiddenAt = 0L
    private var lastDigAt = 0L

    private var burstTicks = 0
    private var inBurst = false

    init {
        TickBlink.burstActor = ::clickInBurst

        on<TickStartEvent> { tick() }

        on<MotionEvent.Post> {
            if (aimed == null) return@on
            if (!releaseOnMotion && SilentAim.heldBy(SecretAura) && ++aimTicks <= AIM_TIMEOUT_TICKS) aimOnWire = true else dropAim()
        }

        on<WorldChangeEvent> { forget() }

        on<MessageEvent.Chat> { verdict(message.noControlCodes) }

        on<RenderExtractEvent> {
            val self = mc.player ?: return@on
            for (pos in clickedBlocks.keys) drawStyledBox(box(self.clientLevel(), pos).inflate(0.01), BOX_COLOUR, BoxStyle.FILLED_OUTLINE, false)
            val eye = SilentAim.sentEye(self)
            for (crystal in crystalBoxes) {
                if (crystal.isRemoved) continue
                val at = crystal.boundingBox.inflate(crystal.pickRadius.toDouble())
                if (distance(at, eye) <= self.entityInteractionRange()) drawStyledBox(at, BOX_COLOUR, BoxStyle.FILLED_OUTLINE, false)
                else drawWireFrameBox(at, BOX_COLOUR)
            }
        }

        on<OverlayRenderEvent> {
            if (mode != Mode.FOV || !drawCircle || !DungeonUtils.inDungeons) return@on
            val radius = ScreenProjection.circleRadius(fov).roundToInt()
            val x = graphics.guiWidth() / 2
            val y = graphics.guiHeight() / 2
            if (radius > 0) graphics.roundedOutline(x - radius, y - radius, x + radius, y + radius, circleColour.rgba, 1.5f, radius.toFloat())
        }
    }

    override fun onEnable() {
        super.onEnable()
        forget()
    }

    override fun onDisable() {
        forget()
        super.onDisable()
    }

    private fun forget() {
        dropAim()
        crystalBoxes = emptyList()
        clickedBlocks.clear()
        recent.clear()
        lastClicked.clear()
        lastDue = 0
        lookTarget = null
        firedOn = null
    }

    private fun LocalPlayer.clientLevel() = level() as ClientLevel

    private fun reach() = if (mode == Mode.FOV) fovRange else range
    private fun headReach() = if (mode == Mode.FOV) fovSkullRange else skullRange
    private fun blockReach() = if (!DungeonUtils.inBoss) reach() else if (mode == Mode.FOV) fovBossRange else bossRange

    // pacing

    private fun delayNanos() = (if (mode == Mode.TRIGGERBOT) triggerDelay else clickDelay) * 1_000_000L

    private fun due(now: Long) = lastDue == 0L || now - lastDue >= delayNanos()

    private fun clickReady() = if (inBurst) burstTicks >= max(1, ceil(delayNanos() / TICK_NANOS.toDouble()).toInt()) else due(System.nanoTime())

    private fun dueByNextTick() = due(System.nanoTime() + TICK_NANOS)

    /** Counts the next delay from when this click was due, so ticks don't round every delay up. */
    private fun spendDelay() {
        val now = System.nanoTime()
        lastDue = if (lastDue != 0L && now - (lastDue + delayNanos()) < delayNanos()) lastDue + delayNanos() else now
    }

    private fun tick() {
        crystalBoxes = emptyList()
        burstTicks = 0
        val now = System.nanoTime()
        clickedBlocks.values.removeIf { now - it >= delayNanos() }
        val self = mc.player ?: return
        if (!DungeonUtils.inDungeons) return
        val level = self.clientLevel()
        if (mode == Mode.TRIGGERBOT && crystalsLive(self))
            crystalBoxes = level.getEntitiesOfClass(EndCrystal::class.java, self.boundingBox.inflate(CRYSTAL_SHOW_RANGE)) { it.isAlive && !placed(it) }
        if (!DungeonUtils.inBoss && DungeonUtils.currentRoomName in BLACKLISTED_ROOMS) return
        val turning = rotate && mode != Mode.TRIGGERBOT
        if (containerOpen(self) || !clickReady() && !(turning && dueByNextTick())) return
        if (doors && clickReady()) clickDoors(level, self)
        val ready = clickReady()
        if (!ready && !(turning && dueByNextTick()) || bossOnly && !DungeonUtils.inBoss) return
        if (mode == Mode.TRIGGERBOT) trigger(level, self)
        else if (!ready || aimed != null || !crystalsLive(self) || !clickNearbyCrystal(level, self)) scan(level, self)
    }

    private fun containerOpen(self: LocalPlayer) = self.hasContainerOpen() || mc.gui.screen() is AbstractContainerScreen<*>

    // blinks

    private fun clickInBurst() {
        val self = mc.player ?: return
        if (!enabled || !inBlinks) return
        burstTicks++
        inBurst = true
        try {
            if (burstTurn(self.clientLevel(), self)) burstTicks = 0
        } finally {
            inBurst = false
        }
    }

    private fun burstTurn(level: ClientLevel, self: LocalPlayer): Boolean {
        val inBoss = DungeonUtils.inBoss
        if (!DungeonUtils.inDungeons || !clickReady() || containerOpen(self) || bossOnly && !inBoss) return false
        if (!inBoss && (DungeonUtils.currentRoomName in BLACKLISTED_ROOMS || Hotbar.slotOf(self, item) != self.inventory.selectedSlot)) return false
        val hit = crosshairSecret(level, self) ?: return false
        if (!clickSecret(self, hit.blockPos, level.getBlockState(hit.blockPos), hit)) return false
        clickedBlocks[hit.blockPos.immutable()] = System.nanoTime()
        return true
    }

    // energy crystals

    private fun crystalsLive(self: LocalPlayer) =
        crystals && DungeonUtils.inBoss && DungeonUtils.getF7Phase() == M7Phases.P1 && Hotbar.slotOf(self, CRYSTAL_ITEM) == null

    private fun placed(crystal: EndCrystal) = abs(crystal.y - PLACED_CRYSTAL_Y) < 0.01

    private fun distance(box: AABB, eye: Vec3) = RotationUtils.closestPoint(box, eye).distanceTo(eye)

    private fun crystalsInReach(level: ClientLevel, self: LocalPlayer, eye: Vec3): List<EndCrystal> {
        val reach = self.entityInteractionRange()
        return level.getEntitiesOfClass(EndCrystal::class.java, AABB(eye, eye).inflate(reach + 2)) { it.isAlive && !placed(it) && distance(it.boundingBox, eye) <= reach }
    }

    private fun clickNearbyCrystal(level: ClientLevel, self: LocalPlayer): Boolean {
        val sent = SilentAim.sentEye(self)
        val eye = self.eyePosition
        val best = crystalsInReach(level, self, sent).filter {
            mode != Mode.FOV || ScreenProjection.touchesCircle(it.boundingBox, fov) && (!onlyVisible || open(level, self, RotationUtils.closestPoint(it.boundingBox, eye), null))
        }.minByOrNull { distance(it.boundingBox, sent) } ?: return false
        val box = best.boundingBox
        return clickCrystal(self, best, if (box.contains(eye)) eye else box.clip(eye, box.center).orElse(box.center))
    }

    private fun crosshairCrystal(level: ClientLevel, self: LocalPlayer): EntityHitResult? {
        val sent = SilentAim.sentEye(self)
        val reach = self.entityInteractionRange()
        val from = self.eyePosition
        val to = from.add(self.getViewVector(1f).scale(reach + 2))
        val blocked = RotationUtils.clip(self, from, to).location.distanceToSqr(from)
        return crystalsInReach(level, self, sent).mapNotNull { crystal ->
            val box = crystal.boundingBox.inflate(crystal.pickRadius.toDouble())
            val at = if (box.contains(from)) from else box.clip(from, to).orElse(null) ?: return@mapNotNull null
            EntityHitResult(crystal, at).takeIf { at.distanceTo(sent) <= reach && at.distanceToSqr(from) <= blocked }
        }.minByOrNull { it.location.distanceToSqr(from) }
    }

    private fun clickCrystal(self: LocalPlayer, crystal: EndCrystal, at: Vec3): Boolean {
        if (!clickReady()) return false
        spendDelay()
        mc.gameMode?.interact(self, crystal, EntityHitResult(crystal, at), InteractionHand.MAIN_HAND)
        pling(self)
        return true
    }

    // triggerbot

    private fun trigger(level: ClientLevel, self: LocalPlayer) {
        val crystal = if (crystalsLive(self)) crosshairCrystal(level, self) else null
        val hit = if (crystal == null) crosshairSecret(level, self) else null
        val look: Any? = crystal?.entity?.id ?: hit?.blockPos?.immutable()
        val now = System.nanoTime()
        if (look != lookTarget) {
            lookTarget = look
            lookSince = now
            firedOn = null
        }
        if (look == null || look == firedOn || now - lookSince < delayNanos() - TICK_NANOS / 2) return
        if (crystal != null) {
            if (clickCrystal(self, crystal.entity as EndCrystal, crystal.location)) firedOn = look
            return
        }
        val target = look as BlockPos
        val clicking = withSafeItem(self, {
            val still = crosshairSecret(level, self)?.takeIf { it.blockPos == target }
            if (still != null && clickSecret(self, target, level.getBlockState(target), still)) firedOn = target else clickedBlocks.remove(target)
        })
        if (!clicking) return
        clickedBlocks[target] = now
        pling(self)
    }

    private fun crosshairSecret(level: ClientLevel, self: LocalPlayer): BlockHitResult? {
        val reach = if (DungeonUtils.inBoss) bossRange else range
        val from = self.eyePosition
        val hit = RotationUtils.clip(self, from, from.add(self.getViewVector(1f).scale(max(reach, skullRange) + 2)))
        if (hit.type != HitResult.Type.BLOCK || !wanted(level, hit.blockPos, System.currentTimeMillis())) return null
        return hit.takeIf { cubeReach(SilentAim.sentEye(self), it.blockPos) <= if (level.getBlockState(it.blockPos).block is AbstractSkullBlock) skullRange else reach }
    }

    // nearby and fov

    private fun scan(level: ClientLevel, self: LocalPlayer) {
        val eye = SilentAim.sentEye(self)
        val reach = blockReach()
        val cube = max(reach, headReach())
        if (aimed != null && !rotate) dropAim()
        aimed?.let { held ->
            if (releaseOnMotion) return
            if (!SilentAim.heldBy(this) || !withinReach(level, eye, held)) dropAim() else if (!aimOnWire) return
        }
        var target = aimed
        if (target == null) {
            val picked = nextTarget(level, self, eye, cube)
            val now = System.currentTimeMillis()
            if (hiddenTarget != null && !DungeonUtils.inBoss && (picked == null || picked in lastClicked) && dig(level, self, hiddenTarget!!, now)) return
            if (picked == null || picked == digSecret && now - lastDigAt < ServerUtils.currentPing + 100L) return
            if (rotate) return aimAt(level, self, eye, picked, reach, cube + 2)
            target = picked
        }
        if (!clickReady()) return
        val hit = if (rotate) aimedHit(level, self, target, cube) else hitVector(level, target, eye)
        if (hit == null) {
            if (rotate) {
                dropAim()
                aimAt(level, self, eye, target, reach, cube + 2)
            }
            return
        }
        val clicking = withSafeItem(self, { clickIfStillThere(level, self, target, cube) }, { if (target == aimed) dropAim() })
        if (!clicking) return
        // a click that went out at once, or one the swap still owes
        if (target in lastClicked || !SilentSwap.free()) clickedBlocks[target] = System.nanoTime()
        pling(self)
    }

    /** Runs [act] with the safe item in hand, now if it's held already. False when it can't be. */
    private fun withSafeItem(self: LocalPlayer, act: () -> Unit, dropped: () -> Unit = {}): Boolean {
        val slot = if (DungeonUtils.inBoss) self.inventory.selectedSlot else Hotbar.slotOf(self, item) ?: return false
        if (!SilentSwap.free()) return false
        if (slot == self.inventory.selectedSlot) {
            act()
            return true
        }
        return SilentSwap.useSlot(slot, act, dropped)
    }

    private fun clickIfStillThere(level: ClientLevel, self: LocalPlayer, target: BlockPos, cube: Double) {
        if (!clickReady()) {
            clickedBlocks.remove(target)
            return
        }
        val left = mode == Mode.FOV && (!ScreenProjection.touchesCircle(AABB(target), fov) || onlyVisible && !seen(level, self, target))
        val eye = SilentAim.sentEye(self)
        val hit = when {
            left || !withinReach(level, eye, target) -> null
            !rotate -> hitVector(level, target, eye)
            target == aimed && SilentAim.heldBy(this) -> aimedHit(level, self, target, cube)
            else -> null
        }
        if (hit != null) {
            clickSecret(self, target, level.getBlockState(target), hit)
            return
        }
        clickedBlocks.remove(target)
        if (target == aimed) dropAim()
    }

    /** The first secret not clicked yet, else the one clicked longest ago. */
    private fun nextTarget(level: ClientLevel, self: LocalPlayer, eye: Vec3, cube: Double): BlockPos? {
        hiddenTarget = null
        val now = System.currentTimeMillis()
        var oldest: BlockPos? = null
        var oldestAt = Long.MAX_VALUE
        for (pos in BlockPos.betweenClosed(BlockPos.containing(eye.add(-cube, -cube, -cube)), BlockPos.containing(eye.add(cube, cube, cube)))) {
            if (!wanted(level, pos, now) || !withinReach(level, eye, pos)) continue
            if (mode == Mode.FOV && !ScreenProjection.touchesCircle(box(level, pos), fov)) continue
            val clickedAt = lastClicked[pos]
            if (mode == Mode.FOV && (onlyVisible || fov <= 0.0) && !seen(level, self, pos)) {
                if (breakInWay && onlyVisible && clickedAt == null && hiddenTarget == null) hiddenTarget = pos.immutable()
                continue
            }
            if (clickedAt == null) return pos.immutable()
            if (clickedAt < oldestAt) {
                oldest = pos.immutable()
                oldestAt = clickedAt
            }
        }
        return oldest
    }

    private fun isSecret(block: Block) = block is ChestBlock || block is LeverBlock || block is AbstractSkullBlock

    private fun wanted(level: ClientLevel, pos: BlockPos, now: Long): Boolean {
        val state = level.getBlockState(pos)
        val block = state.block
        if (!isSecret(block)) return false
        val clickedAt = lastClicked[pos]
        if (block is LeverBlock) {
            if (lightsLever(pos) && !lightsTurn(pos)) return false
            val waiting = clickedAt != null && SecretSignals.answeredAt(pos) < clickedAt && now - clickedAt < UNANSWERED_RETRY_MS
            if (waiting || SecretSignals.writtenOff(pos) || SecretSignals.flipStands(pos, state)) return false
        }
        if (once && (SecretSignals.isSpent(pos) || clickedAt != null && (SecretSignals.answeredAt(pos) >= clickedAt || now - clickedAt < UNANSWERED_RETRY_MS))) return false
        return block !is AbstractSkullBlock || secretHead(level, pos)
    }

    private fun secretHead(level: ClientLevel, pos: BlockPos): Boolean {
        val owner = (level.getBlockEntity(pos) as? SkullBlockEntity)?.ownerProfile ?: return false
        return owner.partialProfile().id().toString() in SECRET_HEADS
    }

    // the lights device's levers, split between section 1 and 2

    private fun lightsLever(pos: BlockPos) = pos.z == 142 && pos.x in 58..62 && pos.y in 133..136

    private fun lightsFirst(pos: BlockPos) = (pos.x == 58 || pos.x == 62) && (pos.y == 133 || pos.y == 136) || pos.x == 60 && (pos.y == 134 || pos.y == 135)

    private fun lightsTurn(pos: BlockPos): Boolean {
        if (lightsRun != P3Sections.runs) {
            lightsRun = P3Sections.runs
            lightsFlipped.clear()
        }
        if (pos in lightsFlipped) return false
        return when (P3Sections.current) {
            0, 1 -> lightsFirst(pos)
            2 -> !lightsFirst(pos)
            else -> false
        }
    }

    // reach and sight

    private fun shape(level: ClientLevel, pos: BlockPos) = level.getBlockState(pos).getShape(level, pos)

    private fun box(level: ClientLevel, pos: BlockPos): AABB = shape(level, pos).let { if (it.isEmpty) AABB(pos) else it.bounds().move(pos) }

    private fun cubeReach(eye: Vec3, pos: BlockPos) = distance(AABB(pos), eye)

    private fun withinReach(level: ClientLevel, eye: Vec3, pos: BlockPos): Boolean {
        val block = level.getBlockState(pos).block
        return isSecret(block) && cubeReach(eye, pos) <= if (block is AbstractSkullBlock) headReach() else blockReach()
    }

    /** Where looking at the block's middle from [eye] meets it. */
    private fun hitVector(level: ClientLevel, pos: BlockPos, eye: Vec3): BlockHitResult? {
        val middle = box(level, pos).center
        return shape(level, pos).clip(eye, middle.add(middle.subtract(eye).normalize()), pos)
    }

    /** Where the rotation the server has meets the block, or the cube it sits in. */
    private fun aimedHit(level: ClientLevel, self: LocalPlayer, pos: BlockPos, cube: Double): BlockHitResult? {
        val eye = SilentAim.sentEye(self)
        val end = eye.add(RotationUtils.dir(SilentAim.sentYaw(self), SilentAim.sentPitch(self)).scale(cube + 2))
        return shape(level, pos).clip(eye, end, pos) ?: Shapes.block().clip(eye, end, pos)
    }

    private fun blocker(self: LocalPlayer, to: Vec3, ignored: BlockPos?): BlockPos? {
        val hit = self.level().clip(ClipContext(self.eyePosition, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, self))
        return hit.blockPos.takeIf { hit.type != HitResult.Type.MISS && it != ignored }
    }

    private fun open(level: ClientLevel, self: LocalPlayer, to: Vec3, ignored: BlockPos?) = blocker(self, to, ignored) == null

    private fun seen(level: ClientLevel, self: LocalPlayer, pos: BlockPos) =
        open(level, self, if (breakInWay && onlyVisible) box(level, pos).center else RotationUtils.closestPoint(box(level, pos), self.eyePosition), pos)

    // digging towards a hidden secret

    /** True while the hidden secret has this tick, waiting to start or breaking a block. */
    private fun dig(level: ClientLevel, self: LocalPlayer, secret: BlockPos, now: Long): Boolean {
        if (secret != digSecret || now - digHiddenAt > 1000) {
            digSecret = secret
            digWantedAt = now
            digStarted = false
        }
        digHiddenAt = now
        if (!digStarted && now - digWantedAt < digDelay) return true
        val pos = blocker(self, box(level, secret).center, secret) ?: return false
        val state = level.getBlockState(pos)
        if (!diggable(level, pos, state) || AABB(pos).distanceToSqr(SilentAim.sentEye(self)) > self.blockInteractionRange().pow(2)) return false
        val slot = Hotbar.slotOf(self, BREAKER) ?: return false
        if (!SilentSwap.free()) return false
        val act = {
            hitVector(level, pos, self.eyePosition)?.let {
                mc.gameMode?.startDestroyBlock(pos, it.direction)
                self.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT, false)
            }
            Unit
        }
        if (slot == self.inventory.selectedSlot) act() else SilentSwap.useSlot(slot, act)
        digStarted = true
        lastDigAt = now
        return true
    }

    private fun diggable(level: ClientLevel, pos: BlockPos, state: BlockState): Boolean {
        if (state.isAir || state.getDestroySpeed(level, pos) < 0f || DungeonUtils.currentRoom?.type == RoomType.PUZZLE) return false
        return when (state.block) {
            is AbstractSkullBlock, is LeverBlock, is ButtonBlock, is ChestBlock, is AbstractFurnaceBlock, is DispenserBlock, is AbstractCauldronBlock,
            is AbstractBannerBlock, is HopperBlock, is BarrierBlock -> false
            else -> true
        }
    }

    // turning

    private fun aimAt(level: ClientLevel, self: LocalPlayer, eye: Vec3, target: BlockPos, reach: Double, limit: Double) {
        val point = box(level, target).center
        val lever = level.getBlockState(target).block is LeverBlock
        val look = if (lever) leverHeading(self, eye, target, point, reach, limit) ?: return else RotationUtils.look(eye, point)
        if (!SilentAim.set(RotationUtils.continuous(self, look[0]), look[1].coerceIn(-90f, 90f), this)) return
        if (lever) SilentAim.giveWay(this)
        aimed = target
        aimOnWire = false
        releaseOnMotion = false
        aimTicks = 0
    }

    /** A heading that meets the lever from where the next two ticks will be, as close to a walkable eighth turn as it can. */
    private fun leverHeading(self: LocalPlayer, eye: Vec3, lever: BlockPos, point: Vec3, reach: Double, limit: Double): FloatArray? {
        val step = Vec3(self.x - self.xo, self.y - self.yo, self.z - self.zo)
        val first = eye.add(step)
        val second = first.add(step)
        if (cubeReach(first, lever) > reach) return null
        val middle = first.add(step.scale(0.5))
        val direct = RotationUtils.look(middle, point)
        val cube = AABB(lever)
        val limits = listOf(first, second).map { min(limit, max(self.blockInteractionRange(), entry(it, direct[0], direct[1], cube))) }
        fun lands(yaw: Float, pitch: Float): Boolean {
            val inside = cube.deflate(LAND_MARGIN)
            val dir = RotationUtils.dir(yaw, pitch)
            fun meets(from: Vec3, length: Double) = inside.contains(from) || inside.clip(from, from.add(dir.scale(length))).isPresent
            return meets(first, limits[0]) && meets(second, limits[1])
        }
        if (step.horizontalDistanceSqr() <= 1.0E-4) return direct.takeIf { lands(it[0], it[1]) }
        var best: FloatArray? = null
        var bestError = Float.MAX_VALUE
        for (eighths in -3..4) {
            val eighth = self.yRot + 45f * eighths
            val gap = Mth.wrapDegrees(direct[0] - eighth)
            if (abs(gap) > 45f) continue
            for (part in 0..HEADING_PARTS) {
                val yaw = eighth + gap * part / HEADING_PARTS
                val pitch = if (part == HEADING_PARTS) direct[1] else pitchThrough(middle, yaw, cube, point.y) ?: continue
                if (!lands(yaw, pitch)) continue
                val error = abs(gap) * part / HEADING_PARTS
                if (error < bestError) {
                    best = floatArrayOf(yaw, pitch)
                    bestError = error
                }
                break
            }
        }
        return best
    }

    /** The pitch that puts height [y] halfway through [cube] when looking along [yaw], or null if that misses it. */
    private fun pitchThrough(eye: Vec3, yaw: Float, cube: AABB, y: Double): Float? {
        val dir = RotationUtils.dir(yaw, 0f)
        var near = 0.0
        var far = Double.MAX_VALUE
        for ((along, from, low, high) in listOf(doubleArrayOf(dir.x, eye.x, cube.minX, cube.maxX), doubleArrayOf(dir.z, eye.z, cube.minZ, cube.maxZ))) {
            if (abs(along) < 1.0E-9) {
                if (from !in low..high) return null
                continue
            }
            val a = (low - from) / along
            val b = (high - from) / along
            near = max(near, min(a, b))
            far = min(far, max(a, b))
        }
        if (near > far || far <= 0.001) return null
        return -Math.toDegrees(atan2(y - eye.y, (near + far) / 2)).toFloat()
    }

    private fun entry(eye: Vec3, yaw: Float, pitch: Float, box: AABB): Double =
        if (box.contains(eye)) 0.0 else box.clip(eye, eye.add(RotationUtils.dir(yaw, pitch).scale(64.0))).map { it.distanceTo(eye) }.orElse(Double.MAX_VALUE)

    private fun dropAim() {
        val self = mc.player
        if (self != null && SilentAim.heldBy(this)) {
            // keep the camera yaw continuous with what the server last saw
            val shift = RotationUtils.continuous(self, self.yRot) - self.yRot
            self.yRot += shift
            self.yRotO += shift
        }
        SilentAim.release(this)
        aimed = null
        aimOnWire = false
        releaseOnMotion = false
        aimTicks = 0
    }

    // clicking

    private fun clickSecret(self: LocalPlayer, target: BlockPos, state: BlockState, hit: BlockHitResult): Boolean {
        val at = System.currentTimeMillis()
        if (!click(self, target, state, hit)) return false
        if (target == aimed) releaseOnMotion = true
        lastClicked[target.immutable()] = at
        if (state.block is LeverBlock && lightsLever(target)) lightsFlipped.add(target.immutable())
        return true
    }

    private fun click(self: LocalPlayer, target: BlockPos, state: BlockState, hit: BlockHitResult): Boolean {
        val gameMode = mc.gameMode ?: return false
        if (!clickReady()) return false
        spendDelay()
        SecretSignals.attempted(target, state)
        recent.add(Recent(target.immutable(), System.currentTimeMillis()))
        gameMode.useItemOn(self, InteractionHand.MAIN_HAND, hit)
        if (showClick) self.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT, false) else self.connection.send(ServerboundPunchPacket.INSTANCE)
        return true
    }

    private fun pling(self: LocalPlayer) = self.playSound(SoundEvents.NOTE_BLOCK_PLING.value(), 0.1f, 1f)

    // doors

    private fun isDoor(block: Block) = block == Blocks.COAL_BLOCK || block == Blocks.DYED_TERRACOTTA.red()

    private fun hasKey(block: Block) = if (block == Blocks.COAL_BLOCK) ScoreboardUtils.hasWitherKey() else ScoreboardUtils.hasBloodKey()

    private fun clickDoors(level: ClientLevel, self: LocalPlayer) {
        val eye = SilentAim.sentEye(self)
        fun clickable(pos: BlockPos) = level.getBlockState(pos).block.let { isDoor(it) && hasKey(it) } && cubeReach(eye, pos) <= reach()
        val door = DungeonScan.doors.values.asSequence()
            .filter { abs(it.worldX - eye.x) < 10 && abs(it.worldZ - eye.z) < 10 }
            .flatMap { BlockPos.betweenClosed(it.worldX - 1, DOOR_Y, it.worldZ - 1, it.worldX + 1, DOOR_Y + 3, it.worldZ + 1).map(BlockPos::immutable) }
            .filter { it !in clickedBlocks && clickable(it) }
            .minByOrNull { cubeReach(eye, it) } ?: return
        if (hitVector(level, door, eye) == null || !SilentSwap.free()) return
        if (faceDoor && mode == Mode.NEARBY) RotationUtils.face(self, RotationUtils.look(eye, Vec3.atCenterOf(door))[0], RotationUtils.look(self.eyePosition, Vec3.atCenterOf(door))[1])
        val act = {
            val from = SilentAim.sentEye(self)
            val state = level.getBlockState(door)
            val hit = if (isDoor(state.block) && hasKey(state.block) && cubeReach(from, door) <= reach()) hitVector(level, door, from) else null
            if (hit == null || !click(self, door, state, hit)) clickedBlocks.remove(door)
            Unit
        }
        clickedBlocks[door] = System.nanoTime()
        val slot = Hotbar.slotOf(self, item) ?: self.inventory.selectedSlot
        if (slot == self.inventory.selectedSlot) act() else SilentSwap.useSlot(slot, act) { clickedBlocks.remove(door) }
    }

    /** "Already searched" names no block, so it's pinned on the only unanswered click it can be about. */
    private fun verdict(line: String) {
        if (SPENT_LINES.none { line.startsWith(it) }) return
        val level = mc.level ?: return
        val now = System.currentTimeMillis()
        recent.removeIf { now - it.at > VERDICT_WINDOW_MS }
        val fitting = recent.filter { level.getBlockState(it.pos).block.let { block -> if ("lever" in line) block is LeverBlock else block is ChestBlock } }
        val finished = fitting.firstOrNull { SecretSignals.isSpent(it.pos) }
        if (finished != null) {
            recent.remove(finished)
            return
        }
        val fresh = fitting.filter { SecretSignals.answeredAt(it.pos) < it.at }
        if (fresh.map { it.pos }.distinct().size != 1) return
        SecretSignals.spend(fresh.first().pos)
        recent.remove(fresh.first())
    }
}
