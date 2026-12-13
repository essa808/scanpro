package com.essa.scanpro.imaging

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class InkBoundsTest {

    @Test
    fun boundsWrapTheVisibleInk() {
        val width = 5
        val height = 4
        val pixels = IntArray(width * height)
        pixels[1 * width + 1] = 0x80000000.toInt()
        pixels[3 * width + 2] = 0xFF000000.toInt()
        assertArrayEquals(intArrayOf(1, 1, 2, 3), ImageOps.inkBounds(pixels, width, height, 8))
    }

    @Test
    fun fullyTransparentHasNoBounds() {
        assertNull(ImageOps.inkBounds(IntArray(20), 5, 4, 8))
    }

    @Test
    fun faintAntiAliasingIsIgnored() {
        val width = 3
        val height = 3
        val pixels = IntArray(width * height)
        pixels[4] = 0x08000000
        assertNull(ImageOps.inkBounds(pixels, width, height, 8))
    }

    private fun assertArrayEquals(expected: IntArray, actual: IntArray?) {
        assertEquals(expected.toList(), actual?.toList())
    }
}
