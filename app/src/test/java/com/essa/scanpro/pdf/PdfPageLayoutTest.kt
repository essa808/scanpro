package com.essa.scanpro.pdf

import org.junit.Assert.assertEquals
import org.junit.Test

class PdfPageLayoutTest {

    @Test
    fun fitsPortraitImageCenteredOnA4() {
        val rect = PdfPageLayout.fit(1000, 1414, 595f, 842f)
        assertEquals(0f, rect.x, 0.5f)
        assertEquals(0f, rect.y, 0.5f)
        assertEquals(595f, rect.width, 0.5f)
        assertEquals(841.3f, rect.height, 1f)
    }

    @Test
    fun fitsLandscapeImageCenteredVertically() {
        val rect = PdfPageLayout.fit(2000, 1000, 595f, 842f)
        assertEquals(0f, rect.x, 0.5f)
        assertEquals((842f - 297.5f) / 2f, rect.y, 0.6f)
        assertEquals(595f, rect.width, 0.5f)
        assertEquals(297.5f, rect.height, 0.6f)
    }

    @Test
    fun autoPageSizeKeepsAspectRatio() {
        val size = PdfPageLayout.autoPageSize(1000, 2000)
        assertEquals(421f, size.first, 0.6f)
        assertEquals(842f, size.second, 0.6f)
    }
}
