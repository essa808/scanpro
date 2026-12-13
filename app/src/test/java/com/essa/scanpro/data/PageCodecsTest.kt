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

    @Test
    fun cropWithNineTokensAndOneJunkTokenReturnsNull() {
        // 9 tokens: the junk token must not be dropped so the remaining values shift corners.
        assertEquals(null, PageCodecs.decodeCrop("0.1,0.2,0.9,junk,0.1,0.8,0.95,0.05,0.9"))
    }

    @Test
    fun nonFiniteCropTokensReturnNull() {
        // "NaN" parses as a Float and coerceIn passes NaN through, so it must be rejected explicitly.
        assertEquals(null, PageCodecs.decodeCrop("NaN,0.2,0.9,0.1,0.8,0.95,0.05,0.9"))
    }

    @Test
    fun outOfRangeCropValuesAreClampedToUnitSquare() {
        val decoded = PageCodecs.decodeCrop("-0.5,0.2,1.4,0.1,0.8,1.75,0.05,0.9")
        assertNotNull(decoded)
        decoded!!
        assertEquals(4, decoded.size)
        assertEquals(0f, decoded[0].x, 0f)
        assertEquals(0.2f, decoded[0].y, 0.0001f)
        assertEquals(1f, decoded[1].x, 0f)
        assertEquals(0.1f, decoded[1].y, 0.0001f)
        assertEquals(0.8f, decoded[2].x, 0.0001f)
        assertEquals(1f, decoded[2].y, 0f)
        assertEquals(0.05f, decoded[3].x, 0.0001f)
        assertEquals(0.9f, decoded[3].y, 0.0001f)
    }
}
