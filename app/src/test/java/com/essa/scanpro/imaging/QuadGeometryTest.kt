package com.essa.scanpro.imaging

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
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
    fun ordersRotatedDiamondClockwiseWithoutDuplicates() {
        // Point-symmetric quad (a page photographed at ~45°). Sums/differences tie on
        // pairs of corners, so a min/max x+y / x-y ordering would return the same
        // point twice and produce a singular homography in Task 4.
        val diamond = listOf(
            QuadPoint(50f, 0f),
            QuadPoint(100f, 50f),
            QuadPoint(50f, 100f),
            QuadPoint(0f, 50f)
        )
        val ordered = QuadGeometry.orderCorners(diamond)

        assertEquals(4, ordered.size)
        // Multiset of input corners is preserved...
        assertEquals(diamond.sortedWith(compareBy({ it.x }, { it.y })), ordered.sortedWith(compareBy({ it.x }, { it.y })))
        // ...and all four output corners are distinct.
        assertEquals(4, ordered.toSet().size)
        // Consecutive corners (cyclically) are distinct.
        ordered.zipWithNext().forEach { (a, b) -> assertNotEquals(a, b) }
        assertNotEquals(ordered.first(), ordered.last())
        // Clockwise cyclic order, starting at min (x + y), tie-broken by min x.
        assertEquals(
            listOf(
                QuadPoint(0f, 50f),
                QuadPoint(50f, 0f),
                QuadPoint(100f, 50f),
                QuadPoint(50f, 100f)
            ),
            ordered
        )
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
