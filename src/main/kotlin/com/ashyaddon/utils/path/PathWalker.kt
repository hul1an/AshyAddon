package com.ashyaddon.utils.path

import com.ashyaddon.utils.MoveFix
import com.ashyaddon.utils.RotationUtils
import net.minecraft.client.player.ClientInput
import net.minecraft.client.player.LocalPlayer
import net.minecraft.world.entity.player.Input
import net.minecraft.world.phys.Vec2
import net.minecraft.world.phys.Vec3
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/** Walks to a spot with the movement keys: straight at it when nothing is in the way, else along a searched path. */
internal class PathWalker {
    private var search: PathSearch? = null
    private var path: List<Vec3> = emptyList()
    private var next = 0
    private var goal: Vec3? = null
    private var searchIn = 0
    private var last: Vec3? = null
    private var stuck = 0
    private var backTicks = 0
    private var backYaw = 0f
    private var jump = false
    private var sprint = false
    private var detour = false
    private var waited = 0
    private val debt = DoubleArray(1)

    /** Which way to walk this tick, or null to stand still. */
    var yaw: Float? = null
        private set

    fun stop() {
        yaw = null
        last = null
        stuck = 0
        backTicks = 0
    }

    fun reset() {
        stop()
        search = null
        path = emptyList()
        goal = null
        searchIn = 0
        detour = false
        waited = 0
    }

    /** With [patient] it stands still for a while when the only way is a long way round, for a target that comes to us anyway. */
    fun walk(self: LocalPlayer, spot: Vec3, closeEnough: Double, patient: Boolean = false) {
        val at = self.position()
        val ground = Ground(self.level())
        val to = ground.below(spot)
        if (flat(at, to) <= closeEnough && abs(at.y - to.y) < SAME_FLOOR) return stop()

        stuck = if (last?.let { flat(it, at) < MOVING } == true) stuck + 1 else 0
        last = at
        if (searchIn > 0) searchIn--
        if (backTicks > 0) {
            backTicks--
            yaw = backYaw
            return
        }
        val heading = if (ground.straight(at, to)) to.also { dropPath() } else follow(self, ground, at, to, closeEnough)
        if (!detour) waited = 0
        else if (patient && waited++ < WAIT_TICKS) {
            yaw = null
            last = null
            return
        }
        val ahead = RotationUtils.look(at, heading)[0]
        yaw = ahead
        sprint = flat(at, to) > SPRINT_FROM
        jump = self.onGround() && self.horizontalCollision && (heading.y > at.y + Ground.STEP || stuck > STUCK_JUMP)
        if (stuck > STUCK_BACK) {
            stuck = 0
            backTicks = BACK_TICKS
            backYaw = ahead + 180f + Random.nextInt(-60, 61)
            jump = false
            dropPath()
        }
    }

    /** Swaps the pressed keys for ones that walk along [yaw], relative to the camera. */
    fun steer(self: LocalPlayer, input: ClientInput) {
        val yaw = yaw ?: return
        val keys = input.keyPresses
        val (forward, strafe) = MoveFix.straight(yaw, self.yRot, 1.0, 0.0, debt)
        input.keyPresses = Input(forward > 0, forward < 0, strafe > 0, strafe < 0, keys.jump() || jump, keys.shift(), sprint)
        input.moveVector = Vec2(strafe.toFloat(), forward.toFloat()).normalized()
    }

    private fun follow(self: LocalPlayer, ground: Ground, at: Vec3, to: Vec3, closeEnough: Double): Vec3 {
        val old = goal
        if (search == null && searchIn == 0 && (old == null || flat(old, to) > GOAL_MOVED || abs(old.y - to.y) > GOAL_MOVED)) {
            goal = to
            searchIn = SEARCH_EVERY
            // paths go by block middles, so nothing closer than this is sure to have one
            search = PathSearch(self.level(), at, to, max(closeEnough, 0.75))
        }
        search?.let {
            it.run(BUDGET)
            path = it.path ?: return@let
            next = 0
            search = null
            detour = path.zipWithNext { a, b -> a.distanceTo(b) }.sum() > flat(at, to) * 2 + DETOUR
        }
        // left over from another goal, and it leads away from this one
        val stale = search != null || goal?.let { flat(it, to) > GOAL_MOVED } == true
        if (stale && path.isNotEmpty() && flat(path.last(), to) > max(flat(at, to), GOAL_MOVED)) path = emptyList()
        while (next < path.size && flat(at, path[next]) < REACHED && abs(at.y - path[next].y) < SAME_FLOOR) next++
        if (next >= path.size) {
            if (search == null) goal = null
            return to
        }
        for (i in min(next + LOOK_AHEAD, path.lastIndex) downTo next + 1) if (ground.straight(at, path[i])) {
            next = i
            break
        }
        if (flat(at, path[next]) > LOST) goal = null
        return path[next]
    }

    private fun dropPath() {
        search = null
        path = emptyList()
        goal = null
        detour = false
    }

    private fun flat(a: Vec3, b: Vec3) = hypot(a.x - b.x, a.z - b.z)

    private companion object {
        const val BUDGET = 1200
        const val SEARCH_EVERY = 10
        const val LOOK_AHEAD = 10
        const val REACHED = 0.5
        const val SAME_FLOOR = 1.3
        const val GOAL_MOVED = 2.0
        const val LOST = 5.0
        const val DETOUR = 12.0
        const val WAIT_TICKS = 200
        const val SPRINT_FROM = 3.0
        const val MOVING = 0.05
        const val STUCK_JUMP = 8
        const val STUCK_BACK = 30
        const val BACK_TICKS = 8
    }
}
