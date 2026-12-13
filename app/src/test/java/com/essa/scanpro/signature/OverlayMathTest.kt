package com.essa.scanpro.signature

import com.essa.scanpro.data.SignatureOverlayData
import org.junit.Assert.assertEquals
import org.junit.Test

class OverlayMathTest {

    @Test
    fun placementUsesFractionsAndKeepsAspectRatio() {
        val data = SignatureOverlayData(0.5f, 0.25f, 0.4f, 0f, "sig.png")
        val placement = OverlayMath.placement(data, 1000, 2000, 400, 200)
        assertEquals(500f, placement.centerX, 0.01f)
        assertEquals(500f, placement.centerY, 0.01f)
        assertEquals(400f, placement.width, 0.01f)
        assertEquals(200f, placement.height, 0.01f)
    }

    @Test
    fun clampsFractionsIntoPage() {
        assertEquals(0f to 0f, OverlayMath.clampFractions(-0.2f, -1f))
        assertEquals(1f to 1f, OverlayMath.clampFractions(2f, 3f))
    }

    @Test
    fun rotationFollowsClockwisePageTurn() {
        val rotated = OverlayMath.rotated(SignatureOverlayData(0.2f, 0.3f, 0.4f, 0f, "sig.png"))
        assertEquals(0.7f, rotated.xFrac, 0.001f)
        assertEquals(0.2f, rotated.yFrac, 0.001f)
        assertEquals(90f, rotated.rotation, 0.001f)
    }

    @Test
    fun widthIsProportionalToShorterPageSideOnLandscape() {
        val data = SignatureOverlayData(0.5f, 0.5f, 0.4f, 0f, "sig.png")
        val placement = OverlayMath.placement(data, 2000, 1000, 400, 200)
        assertEquals(400f, placement.width, 0.01f)
        assertEquals(200f, placement.height, 0.01f)
    }
}
