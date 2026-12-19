package com.ashyaddon.features.rift

import com.ashyaddon.Categories
import com.ashyaddon.events.TickStartEvent
import com.ashyaddon.events.WorldChangeEvent
import com.ashyaddon.utils.ItemTags
import com.ashyaddon.utils.RotationUtils
import com.ashyaddon.utils.SilentAim
import com.odtheking.odin.events.MessageEvent
import com.odtheking.odin.events.PacketEvent
import com.odtheking.odin.events.core.on
import com.odtheking.odin.features.Module
import com.odtheking.odin.utils.noControlCodes
import com.odtheking.odin.utils.skyblock.Island
import com.odtheking.odin.utils.skyblock.LocationUtils
import net.minecraft.client.player.LocalPlayer
import net.minecraft.core.particles.DustParticleOptions
import net.minecraft.core.particles.ParticleOptions
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket
import net.minecraft.world.phys.Vec3
import java.util.ArrayDeque
import java.util.PriorityQueue
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The glyph is drawn in particles. Collects recent particles, floods out the band of one kind around the one you look at,
 * orders it into a line from its left end, then walks the server-side aim along it at a steady speed.
 */
object AutoGlyph : Module(
    name = "(A) Auto Glyph",
    category = Categories.RIFT,
    description = "While you hold the Warding Diamathame, traces the glyph you are looking at, end to end. Your camera does not move."
) {
    private class Particle(val at: Vec3, val kind: String, val nanos: Long)

    private const val WAND_ID = "WAND_OF_WARDING"
    private const val SUCCESS = "A Warding Spell layer has been casted upon the house!"
    private const val FAILURE = "Warding Spells must be cast precisely!"
    private const val KEEP_NANOS = 2_000_000_000L
    private const val KEEP_MAX = 6000
    private const val GATHER_RANGE = 24.0
    // degrees from the crosshair, or blocks from you, for a particle to count as the one you mean
    private const val LOOKED_AT = 8f
    private const val NEAR = 4.0
    private const val COOLDOWN_TICKS = 60
    // particles of one band are at most this far apart
    private const val LINK = 1.0
    private const val MIN_POINTS = 30
    private const val ON_START = 1.5f
    private const val MAX_TURN = 30f
    private const val HOLD_END = 5
    // ticks the wand has to be held before tracing, so the glyph has finished drawing
    private const val SETTLE_TICKS = 40
    // blocks of glyph per tick
    private const val SPEED = 0.05

    private val recent = ArrayDeque<Particle>()
    private var path: List<Vec3>? = null
    private var along = 0.0
    private var holdEnd = 0
    private var aiming = false
    private val carry = FloatArray(2)
    private var heldTicks = 0
    private var cooldown = 0

    init {
        on<PacketEvent.Receive> {
            val particles = packet as? ClientboundLevelParticlesPacket ?: return@on
            mc.execute { onParticles(particles) }
        }
        on<TickStartEvent> {
            val self = mc.player
            val now = System.nanoTime()
            while (recent.isNotEmpty() && now - recent.peekFirst().nanos > KEEP_NANOS) recent.removeFirst()
            when {
                self == null || mc.gui.screen() != null || !holding(self) -> {
                    stop()
                    heldTicks = 0
                }
                heldTicks < SETTLE_TICKS -> heldTicks++
                cooldown > 0 -> cooldown--
                path == null -> start(self)
                else -> trace(self)
            }
        }
        on<MessageEvent.Chat> {
            val line = message.noControlCodes.trim()
            if ((line == SUCCESS || line == FAILURE) && path != null) finish()
        }
        on<WorldChangeEvent> {
            stop()
            recent.clear()
        }
    }

    override fun onDisable() {
        heldTicks = 0
        stop()
        recent.clear()
        cooldown = 0
        super.onDisable()
    }

    private fun onParticles(particles: ClientboundLevelParticlesPacket) {
        val self = mc.player ?: return
        if (!holding(self)) return
        val at = Vec3(particles.x, particles.y, particles.z)
        if (at.distanceToSqr(self.eyePosition) > GATHER_RANGE * GATHER_RANGE) return
        recent.addLast(Particle(at, kind(particles.particle), System.nanoTime()))
        while (recent.size > KEEP_MAX) recent.removeFirst()
    }

    private fun kind(options: ParticleOptions): String {
        val type = BuiltInRegistries.PARTICLE_TYPE.getKey(options.type).toString()
        return if (options is DustParticleOptions) type + options.color else type
    }

    private fun start(self: LocalPlayer) {
        val eye = self.eyePosition
        val camera = mc.gameRenderer.mainCamera()
        val from = camera.position()
        val yaw = camera.yRot()
        val pitch = camera.xRot()
        val looked = recent.minByOrNull { val look = RotationUtils.look(from, it.at); RotationUtils.angleBetween(yaw, pitch, look[0], look[1]) }
        val close = recent.minByOrNull { it.at.distanceTo(eye) }
        val seed = when {
            looked != null && RotationUtils.look(from, looked.at).let { RotationUtils.angleBetween(yaw, pitch, it[0], it[1]) } <= LOOKED_AT -> looked
            close != null && close.at.distanceTo(eye) <= NEAR -> close
            else -> return
        }
        val band = band(seed)
        if (band.size < MIN_POINTS) return
        val yawRad = Math.toRadians(yaw.toDouble())
        val line = path(band, Vec3(cos(yawRad), 0.0, sin(yawRad)))
        if (line.size < 2) return
        path = line
        along = -1.0
        holdEnd = 0
        carry.fill(0f)
    }

    private fun band(seed: Particle): List<Vec3> {
        val kind = recent.filter { it.kind == seed.kind }.map { it.at }.distinct()
        val taken = BooleanArray(kind.size)
        val band = ArrayList<Vec3>()
        val open = ArrayDeque<Vec3>().apply { add(seed.at) }
        while (open.isNotEmpty()) {
            val at = open.poll()
            for (i in kind.indices) {
                if (!taken[i] && kind[i].distanceToSqr(at) <= LINK * LINK) {
                    taken[i] = true
                    band.add(kind[i])
                    open.add(kind[i])
                }
            }
        }
        return band
    }

    private fun trace(self: LocalPlayer) {
        val line = path ?: return
        val eye = SilentAim.sentEye(self)
        val fromYaw = RotationUtils.wireYaw(self)
        val fromPitch = self.xRotLast
        val aim: Vec3
        if (along < 0.0) {
            aim = line.first()
            val want = RotationUtils.look(eye, aim)
            if (RotationUtils.angleBetween(fromYaw, fromPitch, want[0], want[1]) < ON_START) along = 0.0
        } else {
            along += SPEED
            val total = length(line)
            if (along >= total) {
                along = total
                if (++holdEnd > HOLD_END) return finish()
            }
            aim = pointReached(line, along)
        }
        val want = RotationUtils.look(eye, aim)
        val step = RotationUtils.snapStep(fromYaw, fromPitch, RotationUtils.unwrap(want[0], fromYaw), want[1], MAX_TURN, MAX_TURN, carry)
        aiming = SilentAim.set(step[0], step[1], this, true)
        if (!aiming) finish()
    }

    private fun finish() {
        stop()
        cooldown = COOLDOWN_TICKS
    }

    private fun stop() {
        if (aiming) {
            SilentAim.release(this)
            aiming = false
        }
        path = null
    }

    private fun holding(self: LocalPlayer): Boolean {
        if (!LocationUtils.isCurrentArea(Island.Rift)) return false
        val stack = self.mainHandItem
        return ItemTags.skyblockId(stack) == WAND_ID || "Warding Diamathame" in stack.hoverName.string
    }

    /**
     * Orders a band of particles into one line: slices it by path distance from the end on your left,
     * walks the slices depth first, and visits each slice's particles nearest first.
     */
    private fun path(points: List<Vec3>, left: Vec3): List<Vec3> {
        val nodes = points.distinct()
        val n = nodes.size
        if (n < 2) return nodes
        val spacing = spacing(nodes)
        val links = links(nodes, spacing * 1.5)
        val tipA = farthest(distances(nodes, links, 0))
        val fromA = distances(nodes, links, tipA)
        val tipB = farthest(fromA)
        val end = if (nodes[tipA].dot(left) >= nodes[tipB].dot(left)) tipA else tipB
        val fromEnd = if (end == tipA) fromA else distances(nodes, links, end)

        val piece = IntArray(n) { -1 }
        val pieces = ArrayList<MutableList<Int>>()
        for (i in 0 until n) {
            if (piece[i] >= 0 || fromEnd[i].isInfinite()) continue
            val slice = (fromEnd[i] / spacing).roundToInt()
            val members = ArrayList<Int>()
            val open = ArrayDeque<Int>().apply { add(i) }
            piece[i] = pieces.size
            while (open.isNotEmpty()) {
                val at = open.poll()
                members.add(at)
                for (next in links[at]) {
                    if (piece[next] < 0 && !fromEnd[next].isInfinite() && (fromEnd[next] / spacing).roundToInt() == slice) {
                        piece[next] = pieces.size
                        open.add(next)
                    }
                }
            }
            pieces.add(members)
        }

        val count = pieces.size
        val middle = Array(count) { p -> pieces[p].fold(Vec3.ZERO) { sum, m -> sum.add(nodes[m]) }.scale(1.0 / pieces[p].size) }
        val joined = List(count) { ArrayList<Int>() }
        for (i in 0 until n) {
            for (next in links[i]) {
                val a = piece[i]
                val b = piece[next]
                if (a >= 0 && b >= 0 && a != b && b !in joined[a]) {
                    joined[a].add(b)
                    joined[b].add(a)
                }
            }
        }
        val order = ArrayList<Int>()
        walk(piece[end], joined, middle, BooleanArray(count), order)
        trimReturn(order)

        val line = ArrayList<Vec3>()
        for (p in order) {
            val remaining = pieces[p].map { nodes[it] }.toMutableList()
            while (remaining.isNotEmpty()) {
                val from = line.lastOrNull() ?: nodes[end]
                val next = remaining.minBy { it.distanceToSqr(from) }
                remaining.remove(next)
                line.add(next)
            }
        }
        return line
    }

    private fun spacing(nodes: List<Vec3>): Double {
        val nearest = DoubleArray(nodes.size) { i -> sqrt(nodes.indices.filter { it != i }.minOf { nodes[i].distanceToSqr(nodes[it]) }) }
        nearest.sort()
        return max(0.001, nearest[nearest.size / 2])
    }

    private fun walk(start: Int, joined: List<List<Int>>, middle: Array<Vec3>, seen: BooleanArray, line: MutableList<Int>) {
        val stack = ArrayDeque<Int>()
        seen[start] = true
        line.add(start)
        stack.push(start)
        while (stack.isNotEmpty()) {
            val top = stack.peek()
            val chosen = joined[top].filter { !seen[it] }.minByOrNull { middle[it].distanceToSqr(middle[top]) }
            if (chosen == null) {
                stack.pop()
                if (stack.isNotEmpty()) line.add(stack.peek())
            } else {
                seen[chosen] = true
                line.add(chosen)
                stack.push(chosen)
            }
        }
    }

    /** Drops the backtrack after the last new slice. */
    private fun trimReturn(line: MutableList<Int>) {
        val reached = HashSet<Int>()
        var lastNew = 0
        line.forEachIndexed { i, p -> if (reached.add(p)) lastNew = i }
        line.subList(lastNew + 1, line.size).clear()
    }

    private fun links(nodes: List<Vec3>, reach: Double): List<MutableList<Int>> {
        val links = List(nodes.size) { ArrayList<Int>() }
        for (i in nodes.indices) for (j in i + 1 until nodes.size) {
            if (nodes[i].distanceToSqr(nodes[j]) <= reach * reach) {
                links[i].add(j)
                links[j].add(i)
            }
        }
        return links
    }

    private fun distances(nodes: List<Vec3>, links: List<List<Int>>, from: Int): DoubleArray {
        val distance = DoubleArray(nodes.size) { Double.POSITIVE_INFINITY }
        distance[from] = 0.0
        val open = PriorityQueue<Pair<Double, Int>>(compareBy { it.first })
        open.add(0.0 to from)
        while (open.isNotEmpty()) {
            val (d, at) = open.poll()
            if (d > distance[at]) continue
            for (next in links[at]) {
                val through = distance[at] + nodes[at].distanceTo(nodes[next])
                if (through < distance[next]) {
                    distance[next] = through
                    open.add(through to next)
                }
            }
        }
        return distance
    }

    private fun farthest(distance: DoubleArray): Int {
        var best = 0
        for (i in 1 until distance.size) if (!distance[i].isInfinite() && distance[i] > distance[best]) best = i
        return best
    }

    private fun length(line: List<Vec3>) = (1 until line.size).sumOf { line[it - 1].distanceTo(line[it]) }

    private fun pointReached(line: List<Vec3>, distance: Double): Vec3 {
        var left = distance
        for (i in 1 until line.size) {
            val segment = line[i - 1].distanceTo(line[i])
            if (left < segment - 1.0E-9) return line[i - 1]
            left -= segment
        }
        return line.last()
    }
}
