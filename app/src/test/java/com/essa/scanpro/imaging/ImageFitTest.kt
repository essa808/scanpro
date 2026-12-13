package com.essa.scanpro.imaging

import org.junit.Assert.assertEquals
import org.junit.Test

class ImageFitTest {

    @Test
    fun smallSourceUpscalesToBudgetWhenAllowed() {
        assertEquals(2000 to 1370, ImageOps.targetSize(527, 361, 2000, allowUpscale = true))
    }

    @Test
    fun smallSourceStaysWhenUpscaleNotAllowed() {
        assertEquals(527 to 361, ImageOps.targetSize(527, 361, 2000, allowUpscale = false))
    }

    @Test
    fun largeSourceDownscalesToBudget() {
        assertEquals(2000 to 1500, ImageOps.targetSize(4000, 3000, 2000, allowUpscale = false))
        assertEquals(2000 to 1500, ImageOps.targetSize(4000, 3000, 2000, allowUpscale = true))
    }

    @Test
    fun exactFitIsUntouched() {
        assertEquals(2000 to 1333, ImageOps.targetSize(2000, 1333, 2000, allowUpscale = true))
    }

    @Test
    fun portraitUsesHeightAsTheLongSide() {
        assertEquals(800 to 2000, ImageOps.targetSize(1200, 3000, 2000, allowUpscale = false))
        assertEquals(800 to 2000, ImageOps.targetSize(600, 1500, 2000, allowUpscale = true))
    }
}
