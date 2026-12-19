package com.ashyaddon.utils.path

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap
import net.minecraft.core.BlockPos
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3
import java.util.PriorityQueue
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** A* over the blocks a player can stand on, done a slice a tick so a long way doesn't freeze the game. */
internal class PathSearch(level: Level, from: Vec3, private val to: Vec3, private val closeEnough: Double) {
    private class Node(val x: Int, val y: Int, val z: Int, val feet: Double) {
        var cost = Double.MAX_VALUE
        var from: Node? = null
        var crowding = -1.0
        val spot get() = Vec3(x + 0.5, feet, z + 0.5)
    }

    private class Entry(val node: Node, val cost: Double, val total: Double)

    private val ground = Ground(level)
    private val nodes = Long2ObjectOpenHashMap<Node>()
    private val open = PriorityQueue<Entry>(compareBy { it.total })
    private var nearest: Node? = null
    private var looked = 0

    /** The way there, or as near as it gets; null until the search is over. */
    var path: List<Vec3>? = null
        private set

    init {
        val start = startNear(from)
        if (start == null) path = emptyList()
        else {
            start.cost = 0.0
            nearest = start
            open.add(Entry(start, 0.0, guess(start)))
        }
    }

    fun run(budget: Int) {
        var left = budget
        while (path == null && left-- > 0) {
            val entry = open.poll()
            if (entry == null || looked++ > LIMIT) {
                path = trace(nearest)
                return
            }
            val node = entry.node
            if (entry.cost > node.cost) continue
            if (guess(node) < guess(nearest!!)) nearest = node
            if (hypot(node.x + 0.5 - to.x, node.z + 0.5 - to.z) <= closeEnough && abs(node.feet - to.y) < LEVEL) {
                path = trace(node)
                return
            }
            for (dx in -1..1) for (dz in -1..1) if (dx != 0 || dz != 0) step(node, dx, dz)
        }
    }

    private fun step(node: Node, dx: Int, dz: Int) {
        val next = landing(node, dx, dz) ?: return
        val rise = next.feet - node.feet
        val climb = if (rise > Ground.STEP) JUMP_COST else max(0.0, -rise) * DROP_COST
        val cost = node.cost + hypot(dx.toDouble(), dz.toDouble()) + climb + crowding(next)
        if (cost >= next.cost) return
        next.cost = cost
        next.from = node
        open.add(Entry(next, cost, cost + guess(next)))
    }

    private fun landing(node: Node, dx: Int, dz: Int): Node? {
        val here = node.spot
        val x = here.x + dx
        val z = here.z + dz
        for (y in node.y + 2 downTo node.y - MAX_DROP) {
            val next = node(node.x + dx, y, node.z + dz) ?: continue
            val rise = next.feet - node.feet
            if (rise > JUMP) continue
            if (dx != 0 && dz != 0 && abs(rise) > Ground.STEP) return null
            val high = max(node.feet, next.feet)
            if (!ground.clear(here.x, here.z, x, z, high, high + Ground.HEIGHT)) continue
            return next.takeIf { rise >= -Ground.STEP || ground.clear(x, z, x, z, next.feet, node.feet + Ground.HEIGHT) }
        }
        return null
    }

    private fun node(x: Int, y: Int, z: Int): Node? {
        val key = BlockPos.asLong(x, y, z)
        if (nodes.containsKey(key)) return nodes.get(key)
        val feet = ground.stand(x + 0.5, z + 0.5, y.toDouble(), y + 0.999)
        return (if (feet.isNaN()) null else Node(x, y, z, feet)).also { nodes.put(key, it) }
    }

    /** Keeps the way off walls and ledges where there's a choice. */
    private fun crowding(node: Node): Double {
        if (node.crowding < 0) node.crowding = CROWD_COST * SIDES.count { (dx, dz) -> (-1..1).none { node(node.x + dx, node.y + it, node.z + dz) != null } }
        return node.crowding
    }

    private fun startNear(from: Vec3): Node? {
        val x = floor(from.x).toInt()
        val y = floor(from.y + 0.01).toInt()
        val z = floor(from.z).toInt()
        for (drop in 0..MAX_DROP) {
            val found = (-1..1).flatMap { dx -> (-1..1).mapNotNull { dz -> node(x + dx, y - drop, z + dz) } }
            if (found.isNotEmpty()) return found.minBy { hypot(it.x + 0.5 - from.x, it.z + 0.5 - from.z) }
        }
        return null
    }

    private fun guess(node: Node): Double {
        val dx = abs(node.x + 0.5 - to.x)
        val dz = abs(node.z + 0.5 - to.z)
        return max(dx, dz) + (sqrt(2.0) - 1) * min(dx, dz) + abs(node.feet - to.y) * DROP_COST
    }

    private fun trace(end: Node?) = generateSequence(end) { it.from }.map { it.spot }.toList().asReversed()

    private companion object {
        const val LIMIT = 40_000
        const val LEVEL = 2.0
        const val JUMP = 1.2
        const val MAX_DROP = 3
        const val JUMP_COST = 1.5
        const val DROP_COST = 0.5
        const val CROWD_COST = 0.25
        val SIDES = listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)
    }
}
