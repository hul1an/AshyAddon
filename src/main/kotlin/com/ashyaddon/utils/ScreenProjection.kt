package com.ashyaddon.utils

import com.odtheking.odin.OdinMod.mc
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import org.joml.Matrix4f
import org.joml.Vector4f
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.tan

/** Where world points land on the screen, in gui pixels, for the camera as it is now. */
class ScreenProjection private constructor(private val matrix: Matrix4f, private val eye: Vec3, private val halfWidth: Float, private val halfHeight: Float) {

    /** The box on screen as left, top, right, bottom, or null when all of it is behind the camera. */
    fun bounds(box: AABB): FloatArray? {
        var found: FloatArray? = null
        val point = Vector4f()
        for (corner in 0 until 8) {
            val x = if (corner and 1 == 0) box.minX else box.maxX
            val y = if (corner and 2 == 0) box.minY else box.maxY
            val z = if (corner and 4 == 0) box.minZ else box.maxZ
            point.set((x - eye.x).toFloat(), (y - eye.y).toFloat(), (z - eye.z).toFloat(), 1f).mul(matrix)
            if (point.w <= NEAR) continue
            val screenX = halfWidth * (1 + point.x / point.w)
            val screenY = halfHeight * (1 - point.y / point.w)
            val sides = found ?: floatArrayOf(screenX, screenY, screenX, screenY).also { found = it }
            sides[0] = min(sides[0], screenX)
            sides[1] = min(sides[1], screenY)
            sides[2] = max(sides[2], screenX)
            sides[3] = max(sides[3], screenY)
        }
        return found
    }

    companion object {
        private const val NEAR = 0.05f

        fun current(): ScreenProjection {
            val camera = mc.gameRenderer.mainCamera()
            return ScreenProjection(camera.getViewRotationProjectionMatrix(Matrix4f()), camera.position(), mc.window.guiScaledWidth / 2f, mc.window.guiScaledHeight / 2f)
        }

        /** Radius on screen, in gui pixels, of a cone [degrees] wide around the crosshair. */
        fun circleRadius(degrees: Double): Float {
            val halfHeight = mc.window.guiScaledHeight / 2.0
            val halfFov = Math.toRadians(mc.gameRenderer.mainCamera().fov.toDouble()) / 2
            val radius = halfHeight * tan(Math.toRadians(degrees) / 2) / tan(halfFov)
            return min(radius, hypot(mc.window.guiScaledWidth / 2.0, halfHeight)).toFloat()
        }

        /** Whether any of [box] is inside that cone; at 0 degrees, whether the crosshair is on it. */
        fun touchesCircle(box: AABB, degrees: Double): Boolean {
            val camera = mc.gameRenderer.mainCamera()
            val eye = camera.position()
            val forward = Vec3(camera.forwardVector())
            if (degrees <= 0.0) return box.contains(eye) || box.clip(eye, eye.add(forward.scale(64.0))).isPresent
            val left = Vec3(camera.leftVector())
            val up = Vec3(camera.upVector())
            var minH = Double.MAX_VALUE
            var maxH = -Double.MAX_VALUE
            var minV = Double.MAX_VALUE
            var maxV = -Double.MAX_VALUE
            var front = 0
            for (corner in 0 until 8) {
                val to = Vec3(
                    if (corner and 1 == 0) box.minX else box.maxX, if (corner and 2 == 0) box.minY else box.maxY, if (corner and 4 == 0) box.minZ else box.maxZ
                ).subtract(eye)
                val depth = to.dot(forward)
                if (depth <= NEAR) continue
                front++
                val h = to.dot(left) / depth
                val v = to.dot(up) / depth
                minH = min(minH, h)
                maxH = max(maxH, h)
                minV = min(minV, v)
                maxV = max(maxV, v)
            }
            if (front == 0) return false
            if (front < 8) return true
            val h = max(0.0, max(minH, -maxH))
            val v = max(0.0, max(minV, -maxV))
            return hypot(h, v) <= tan(Math.toRadians(degrees) / 2)
        }
    }
}
