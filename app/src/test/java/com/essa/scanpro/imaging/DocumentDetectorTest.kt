package com.essa.scanpro.imaging

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class DocumentDetectorTest {

    private fun frame(w: Int, h: Int, inside: (Int, Int) -> Boolean) = IntArray(w * h) { i ->
        if (inside(i % w, i / w)) WHITE else BLACK
    }

    private fun assertCorner(expected: FloatArray, actual: QuadPoint, tolerance: Float = 0.03f) {
        assertEquals("x", expected[0], actual.x, tolerance)
        assertEquals("y", expected[1], actual.y, tolerance)
    }

    @Test
    fun findsAxisAlignedPageOnDarkSurface() {
        val pixels = frame(200, 300) { x, y -> x in 20..180 && y in 30..270 }
        val quad = DocumentDetector.detectFractions(pixels, 200, 300)
        assertNotNull(quad)
        quad!!
        assertEquals(4, quad.size)
        assertCorner(floatArrayOf(20f / 200f, 30f / 300f), quad[0])
        assertCorner(floatArrayOf(180f / 200f, 30f / 300f), quad[1])
        assertCorner(floatArrayOf(180f / 200f, 270f / 300f), quad[2])
        assertCorner(floatArrayOf(20f / 200f, 270f / 300f), quad[3])
    }

    @Test
    fun findsRotatedPageCorners() {
        val corners = listOf(
            80f to 40f, 180f to 90f, 140f to 230f, 40f to 180f
        )
        val pixels = frame(240, 280) { x, y -> inQuad(corners, x + 0.5f, y + 0.5f) }
        val quad = DocumentDetector.detectFractions(pixels, 240, 280)
        assertNotNull(quad)
        quad!!
        assertCorner(floatArrayOf(80f / 240f, 40f / 280f), quad[0])
        assertCorner(floatArrayOf(180f / 240f, 90f / 280f), quad[1])
        assertCorner(floatArrayOf(140f / 240f, 230f / 280f), quad[2])
        assertCorner(floatArrayOf(40f / 240f, 180f / 280f), quad[3])
    }

    @Test
    fun uniformFrameYieldsNoSuggestion() {
        assertNull(DocumentDetector.detectFractions(IntArray(200 * 200) { WHITE }, 200, 200))
        assertNull(DocumentDetector.detectFractions(IntArray(200 * 200) { BLACK }, 200, 200))
    }

    @Test
    fun tinyBlobYieldsNoSuggestion() {
        val pixels = frame(200, 200) { x, y -> x in 90..110 && y in 90..110 }
        assertNull(DocumentDetector.detectFractions(pixels, 200, 200))
    }

    private fun inQuad(corners: List<Pair<Float, Float>>, x: Float, y: Float): Boolean {
        var sign = 0f
        for (i in corners.indices) {
            val (x1, y1) = corners[i]
            val (x2, y2) = corners[(i + 1) % corners.size]
            val cross = (x2 - x1) * (y - y1) - (y2 - y1) * (x - x1)
            if (cross != 0f) {
                if (sign == 0f) sign = cross else if (sign * cross < 0f) return false
            }
        }
        return true
    }

    private companion object {
        const val WHITE = -1 // 0xFFFFFFFF
        const val BLACK = -16_777_216 // 0xFF000000
    }
}
