package com.essa.scanpro.data

import com.essa.scanpro.imaging.QuadPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class PageCodecsTest {

    @Test
    fun cropRoundTripKeepsFractions() {
        val points = listOf(
            QuadPoint(0.1f, 0.2f), QuadPoint(0.9f, 0.1f),
            QuadPoint(0.8f, 0.95f), QuadPoint(0.05f, 0.9f)
        )
        val decoded = PageCodecs.decodeCrop(PageCodecs.encodeCrop(points))
        assertNotNull(decoded)
        decoded!!
        assertEquals(4, decoded.size)
        for (i in 0 until 4) {
            assertEquals(points[i].x, decoded[i].x, 0.0001f)
            assertEquals(points[i].y, decoded[i].y, 0.0001f)
        }
    }

    @Test
    fun signatureRoundTripKeepsFileName() {
        val overlay = SignatureOverlayData(0.5f, 0.7f, 0.4f, 15f, "sig_a.png")
        val decoded = PageCodecs.decodeSignature(PageCodecs.encodeSignature(overlay))
        assertEquals(overlay, decoded)
    }

    @Test
    fun invalidCropReturnsNull() {
        assertEquals(null, PageCodecs.decodeCrop("1,2,3"))
        assertEquals(null, PageCodecs.decodeCrop(null))
    }
}
