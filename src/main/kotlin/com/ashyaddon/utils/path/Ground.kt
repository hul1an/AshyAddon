package com.ashyaddon.utils.path

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap
import net.minecraft.core.BlockPos
import net.minecraft.tags.FluidTags
import net.minecraft.world.level.Level
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max

/** Where a player fits, from the real block shapes. Remembers the blocks it read, so use one for a tick or a search, not longer. */
internal class Ground(private val level: Level) {
    private val blocks = Long2ObjectOpenHashMap<List<AABB>>()
    private val pos = BlockPos.MutableBlockPos()

    /** The highest floor from [low] to [high] with room to stand on it, or NaN. */
    fun stand(x: Double, z: Double, low: Double, high: Double): Double {
        var top = Double.NaN
        cells(x - HALF, floor(low) - 1, z - HALF, x + HALF, high, z + HALF) {
            if (it.maxY in low..high && !(it.maxY <= top)) top = it.maxY
            true
        }
        if (top.isNaN() || !clear(x, z, x, z, top, top + HEIGHT)) return Double.NaN
        val lava = level.getFluidState(pos.set(floor(x).toInt(), floor(top + 0.1).toInt(), floor(z).toInt())).`is`(FluidTags.LAVA)
        return if (lava) Double.NaN else top
    }

    /** Room for a player's width all the way from one spot to the other, between two heights. */
    fun clear(x1: Double, z1: Double, x2: Double, z2: Double, bottom: Double, top: Double): Boolean {
        val body = AABB(x1, bottom + EDGE, z1, x2, top - EDGE, z2).inflate(HALF - EDGE, 0.0, HALF - EDGE)
        // fences and walls are taller than their block, so start one lower
        return cells(body.minX, body.minY - 1, body.minZ, body.maxX, body.maxY, body.maxZ) { !it.intersects(body) }
    }

    /** The floor under [spot], for targets in the air; [spot] itself if there's none, or only one with ground in between. */
    fun below(spot: Vec3): Vec3 {
        var high = spot.y + STEP
        repeat(FALL) {
            val feet = stand(spot.x, spot.z, high - 1, high)
            if (!feet.isNaN()) return if (open(spot, feet)) Vec3(spot.x, feet, spot.z) else spot
            high--
        }
        return spot
    }

    /** Nothing solid between [spot] and the floor at [feet]. */
    private fun open(spot: Vec3, feet: Double) =
        cells(spot.x - EDGE, feet, spot.z - EDGE, spot.x + EDGE, spot.y, spot.z + EDGE) { it.maxY <= feet + EDGE || it.minY >= spot.y }

    /** Walking right at [to] gets there without a jump, a wall or a real drop. */
    fun straight(from: Vec3, to: Vec3): Boolean {
        val distance = hypot(to.x - from.x, to.z - from.z)
        if (distance > STRAIGHT) return false
        val steps = max(1, ceil(distance / SAMPLE).toInt())
        var last = from
        for (i in 1..steps) {
            val x = from.x + (to.x - from.x) * i / steps
            val z = from.z + (to.z - from.z) * i / steps
            val feet = stand(x, z, last.y - 1.0, last.y + STEP)
            if (feet.isNaN() || !clear(last.x, last.z, x, z, max(last.y, feet), max(last.y, feet) + HEIGHT)) return false
            last = Vec3(x, feet, z)
        }
        return last.y - to.y in -1.0..1.0
    }

    private inline fun cells(minX: Double, minY: Double, minZ: Double, maxX: Double, maxY: Double, maxZ: Double, check: (AABB) -> Boolean): Boolean {
        for (x in floor(minX).toInt()..floor(maxX).toInt()) for (y in floor(minY).toInt()..floor(maxY).toInt()) for (z in floor(minZ).toInt()..floor(maxZ).toInt())
            for (box in boxes(x, y, z)) if (box.maxX > minX && box.minX < maxX && box.maxZ > minZ && box.minZ < maxZ && !check(box)) return false
        return true
    }

    private fun boxes(x: Int, y: Int, z: Int): List<AABB> {
        val key = BlockPos.asLong(x, y, z)
        return blocks.get(key) ?: level.getBlockState(pos.set(x, y, z)).getCollisionShape(level, pos).toAabbs()
            .map { it.move(x.toDouble(), y.toDouble(), z.toDouble()) }.also { blocks.put(key, it) }
    }

    companion object {
        const val STEP = 0.6
        const val HEIGHT = 1.8
        private const val HALF = 0.3
        private const val EDGE = 0.001
        private const val FALL = 16
        private const val STRAIGHT = 16.0
        private const val SAMPLE = 0.4
    }
}
