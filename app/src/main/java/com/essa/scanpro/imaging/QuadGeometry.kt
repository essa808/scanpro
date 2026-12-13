package com.essa.scanpro.imaging

import kotlin.math.atan2
import kotlin.math.hypot

data class QuadPoint(val x: Float, val y: Float)

object QuadGeometry {

    fun orderCorners(points: List<QuadPoint>): List<QuadPoint> {
        require(points.size == 4) { "quad needs 4 points" }
        // Sort by polar angle around the centroid. Screen coordinates have y growing
        // downward, so ascending atan2(y - cy, x - cx) walks the quad clockwise.
        // Angle ordering (unlike min/max of x+y and x-y) never collapses two distinct
        // corners onto one, so point-symmetric quads stay non-degenerate.
        val cx = points.sumOf { it.x.toDouble() } / points.size
        val cy = points.sumOf { it.y.toDouble() } / points.size
        val cyclic = points.sortedBy {
            atan2(it.y.toDouble() - cy, it.x.toDouble() - cx)
        }

        // Rotate the cycle so it starts at the corner closest to the origin, i.e. the
        // top-left one: smallest (x + y), ties broken by smallest x.
        val startIndex = cyclic.indices.minWith(
            compareBy({ cyclic[it].x + cyclic[it].y }, { cyclic[it].x })
        )
        return List(points.size) { cyclic[(startIndex + it) % points.size] }
    }

    fun outputSize(quad: List<QuadPoint>): Pair<Int, Int> {
        val q = orderCorners(quad)
        fun distance(a: QuadPoint, b: QuadPoint): Double =
            hypot((a.x - b.x).toDouble(), (a.y - b.y).toDouble())

        val width = maxOf(distance(q[0], q[1]), distance(q[3], q[2]))
        val height = maxOf(distance(q[0], q[3]), distance(q[1], q[2]))
        return width.toInt().coerceAtLeast(1) to height.toInt().coerceAtLeast(1)
    }
}
