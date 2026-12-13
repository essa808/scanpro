package com.essa.scanpro.imaging

import kotlin.math.hypot

data class QuadPoint(val x: Float, val y: Float)

object QuadGeometry {

    fun orderCorners(points: List<QuadPoint>): List<QuadPoint> {
        require(points.size == 4) { "quad needs 4 points" }
        val topLeft = points.minBy { it.x + it.y }
        val bottomRight = points.maxBy { it.x + it.y }
        val topRight = points.maxBy { it.x - it.y }
        val bottomLeft = points.minBy { it.x - it.y }
        return listOf(topLeft, topRight, bottomRight, bottomLeft)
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
