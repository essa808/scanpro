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

    @Test
    fun viewFitScalesToTheShorterViewSide() {
        val fit = OverlayMath.viewFit(1000, 2000, 500, 1000)
        assertEquals(0.5f, fit.scale, 0.0001f)
        assertEquals(0f, fit.offsetX, 0.01f)
        assertEquals(0f, fit.offsetY, 0.01f)
    }

    @Test
    fun viewFitCentresAWiderViewOnTheVerticalAxis() {
        val fit = OverlayMath.viewFit(1000, 2000, 1000, 2000)
        assertEquals(1f, fit.scale, 0.0001f)
        assertEquals(0f, fit.offsetX, 0.01f)
        assertEquals(0f, fit.offsetY, 0.01f)
        val padded = OverlayMath.viewFit(1000, 2000, 800, 2000)
        assertEquals(0.8f, padded.scale, 0.0001f)
        assertEquals(0f, padded.offsetX, 0.01f)
        assertEquals(200f, padded.offsetY, 0.01f)
    }

    @Test
    fun viewPlacementMapsFractionsIntoViewPixels() {
        val data = SignatureOverlayData(0.5f, 0.25f, 0.4f, 0f, "sig.png")
        val placement =
            OverlayMath.viewPlacement(data, 1000, 2000, 400, 200, 500, 1000)
        assertEquals(250f, placement.centerX, 0.01f)
        assertEquals(250f, placement.centerY, 0.01f)
        assertEquals(200f, placement.width, 0.01f)
        assertEquals(100f, placement.height, 0.01f)
    }

    @Test
    fun dragMovesTheCentreByTheFingerDelta() {
        val data = SignatureOverlayData(0.5f, 0.5f, 0.4f, 0f, "sig.png")
        val moved = OverlayMath.transformed(data, 100f, 200f, 1f, 1000, 2000, 400, 200, 1000, 2000)
        assertEquals(0.6f, moved.xFrac, 0.001f)
        assertEquals(0.6f, moved.yFrac, 0.001f)
        assertEquals(0.4f, moved.widthFrac, 0.001f)
    }

    @Test
    fun pinchScalesTheWidthFraction() {
        val data = SignatureOverlayData(0.5f, 0.5f, 0.4f, 0f, "sig.png")
        val zoomed = OverlayMath.transformed(data, 0f, 0f, 1.5f, 1000, 2000, 400, 200, 1000, 2000)
        assertEquals(0.6f, zoomed.widthFrac, 0.001f)
    }

    @Test
    fun pinchIsClampedToTheUsableSizeRange() {
        val data = SignatureOverlayData(0.5f, 0.5f, 0.4f, 0f, "sig.png")
        assertEquals(
            0.1f,
            OverlayMath.transformed(data, 0f, 0f, 0.01f, 1000, 2000, 400, 200, 1000, 2000).widthFrac,
            0.001f
        )
        assertEquals(
            0.9f,
            OverlayMath.transformed(data, 0f, 0f, 9f, 1000, 2000, 400, 200, 1000, 2000).widthFrac,
            0.001f
        )
    }

    @Test
    fun dragStopsWhenTheWholeBoxLeavesThePage() {
        val data = SignatureOverlayData(0.5f, 0.5f, 0.4f, 0f, "sig.png")
        // Box is 400x200 page px; half fractions are 0.2 (x) and 0.05 (y).
        val far = OverlayMath.transformed(data, 5000f, 5000f, 1f, 1000, 2000, 400, 200, 1000, 2000)
        assertEquals(0.8f, far.xFrac, 0.001f)
        assertEquals(0.95f, far.yFrac, 0.001f)
        val opposite = OverlayMath.transformed(data, -5000f, -5000f, 1f, 1000, 2000, 400, 200, 1000, 2000)
        assertEquals(0.2f, opposite.xFrac, 0.001f)
        assertEquals(0.05f, opposite.yFrac, 0.001f)
    }

    @Test
    fun dragUsesTheShorterSideBasisOnLandscape() {
        val data = SignatureOverlayData(0.5f, 0.5f, 0.4f, 0f, "sig.png")
        // Landscape page 2000x1000: box is 400 wide, so the x half fraction is 0.1.
        val far = OverlayMath.transformed(data, 5000f, 0f, 1f, 2000, 1000, 400, 200, 1000, 500)
        assertEquals(0.9f, far.xFrac, 0.001f)
    }
}
