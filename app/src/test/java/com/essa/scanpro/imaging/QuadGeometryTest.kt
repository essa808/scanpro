package com.essa.scanpro.imaging

import org.junit.Assert.assertEquals
import org.junit.Test

class QuadGeometryTest {

    @Test
    fun ordersCornersClockwiseFromTopLeft() {
        val points = listOf(
            QuadPoint(90f, 95f),
            QuadPoint(10f, 8f),
            QuadPoint(5f, 90f),
            QuadPoint(100f, 12f)
        )
        val ordered = QuadGeometry.orderCorners(points)
        assertEquals(QuadPoint(10f, 8f), ordered[0])
        assertEquals(QuadPoint(100f, 12f), ordered[1])
        assertEquals(QuadPoint(90f, 95f), ordered[2])
        assertEquals(QuadPoint(5f, 90f), ordered[3])
    }

    @Test
    fun outputSizeUsesLongestOppositeEdges() {
        val quad = listOf(
            QuadPoint(0f, 0f), QuadPoint(100f, 0f),
            QuadPoint(100f, 50f), QuadPoint(0f, 50f)
        )
        assertEquals(100 to 50, QuadGeometry.outputSize(quad))
    }

    @Test
    fun outputSizeNeverReturnsZero() {
        val quad = listOf(
            QuadPoint(5f, 5f), QuadPoint(5f, 5f),
            QuadPoint(5f, 5f), QuadPoint(5f, 5f)
        )
        assertEquals(1 to 1, QuadGeometry.outputSize(quad))
    }
}
