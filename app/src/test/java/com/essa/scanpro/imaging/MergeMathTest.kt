package com.essa.scanpro.imaging

import org.junit.Assert.assertEquals
import org.junit.Test

class MergeMathTest {

    @Test
    fun rectUsesFractionsAndKeepsAspectRatio() {
        val placement = MergePlacement(0.5f, 0.25f, 0.4f)
        val rect = MergeMath.rect(placement, 1000, 2000, 400, 200)
        assertEquals(300f, rect.left, 0.01f)
        assertEquals(400f, rect.top, 0.01f)
        assertEquals(400f, rect.width, 0.01f)
        assertEquals(200f, rect.height, 0.01f)
    }

    @Test
    fun rectIsKeyedOffTheShorterSideOnLandscape() {
        val placement = MergePlacement(0.5f, 0.5f, 0.4f)
        val rect = MergeMath.rect(placement, 2000, 1000, 400, 200)
        assertEquals(800f, rect.left, 0.01f)
        assertEquals(400f, rect.top, 0.01f)
        assertEquals(400f, rect.width, 0.01f)
        assertEquals(200f, rect.height, 0.01f)
    }

    @Test
    fun viewRectMapsIntoTheCentredImageView() {
        val placement = MergePlacement(0.5f, 0.25f, 0.4f)
        val rect = MergeMath.viewRect(placement, 1000, 2000, 400, 200, 500, 1000)
        assertEquals(150f, rect.left, 0.01f)
        assertEquals(200f, rect.top, 0.01f)
        assertEquals(200f, rect.width, 0.01f)
        assertEquals(100f, rect.height, 0.01f)
    }

    @Test
    fun dragMovesTheCentreByTheFingerDelta() {
        val placement = MergePlacement(0.5f, 0.5f, 0.4f)
        val moved = MergeMath.transformed(
            placement, 100f, 200f, 1f, 1000, 2000, 400, 200, 1000, 2000
        )
        assertEquals(0.6f, moved.xFrac, 0.001f)
        assertEquals(0.6f, moved.yFrac, 0.001f)
        assertEquals(0.4f, moved.widthFrac, 0.001f)
    }

    @Test
    fun pinchScalesTheWidthFraction() {
        val placement = MergePlacement(0.5f, 0.5f, 0.4f)
        val zoomed = MergeMath.transformed(
            placement, 0f, 0f, 1.5f, 1000, 2000, 400, 200, 1000, 2000
        )
        assertEquals(0.6f, zoomed.widthFrac, 0.001f)
    }

    @Test
    fun pinchIsClampedToTheUsableSizeRange() {
        val placement = MergePlacement(0.5f, 0.5f, 0.4f)
        assertEquals(
            0.1f,
            MergeMath.transformed(placement, 0f, 0f, 0.01f, 1000, 2000, 400, 200, 1000, 2000)
                .widthFrac,
            0.001f
        )
        assertEquals(
            0.9f,
            MergeMath.transformed(placement, 0f, 0f, 9f, 1000, 2000, 400, 200, 1000, 2000)
                .widthFrac,
            0.001f
        )
    }

    @Test
    fun dragClampsTheWholeBoxInsideThePage() {
        val placement = MergePlacement(0.5f, 0.5f, 0.4f)
        // Box is 400x200 page px; half fractions are 0.2 (x) and 0.05 (y).
        val far = MergeMath.transformed(
            placement, 5000f, 5000f, 1f, 1000, 2000, 400, 200, 1000, 2000
        )
        assertEquals(0.8f, far.xFrac, 0.001f)
        assertEquals(0.95f, far.yFrac, 0.001f)
        val opposite = MergeMath.transformed(
            placement, -5000f, -5000f, 1f, 1000, 2000, 400, 200, 1000, 2000
        )
        assertEquals(0.2f, opposite.xFrac, 0.001f)
        assertEquals(0.05f, opposite.yFrac, 0.001f)
    }

    @Test
    fun dragUsesTheShorterSideBasisOnLandscape() {
        val placement = MergePlacement(0.5f, 0.5f, 0.4f)
        // Landscape page 2000x1000: box is 400 wide, so the x half fraction is 0.1.
        val far = MergeMath.transformed(
            placement, 5000f, 0f, 1f, 2000, 1000, 400, 200, 1000, 500
        )
        assertEquals(0.9f, far.xFrac, 0.001f)
    }

    @Test
    fun stackScalesBothImagesToTheNarrowerWidth() {
        val stack = MergeMath.stack(1000, 2000, 800, 600)!!
        assertEquals(800, stack.width)
        assertEquals(1600, stack.topHeight)
        assertEquals(600, stack.bottomHeight)
        assertEquals(16, stack.gap)
        assertEquals(1600 + 16 + 600, stack.height)
        assertEquals(0f, stack.topRect.left, 0.01f)
        assertEquals(0f, stack.topRect.top, 0.01f)
        assertEquals(800f, stack.topRect.width, 0.01f)
        assertEquals(1600f, stack.topRect.height, 0.01f)
        assertEquals(0f, stack.bottomRect.left, 0.01f)
        assertEquals(1616f, stack.bottomRect.top, 0.01f)
        assertEquals(800f, stack.bottomRect.width, 0.01f)
        assertEquals(600f, stack.bottomRect.height, 0.01f)
    }

    @Test
    fun stackScalesTheWiderImageDownToTheCommonWidth() {
        val stack = MergeMath.stack(2000, 1000, 1000, 500)!!
        assertEquals(1000, stack.width)
        assertEquals(500, stack.topHeight)
        assertEquals(500, stack.bottomHeight)
        assertEquals(20, stack.gap)
        assertEquals(1020, stack.height)
    }

    @Test
    fun stackRejectsInvalidDimensions() {
        assertEquals(null, MergeMath.stack(0, 100, 100, 100))
        assertEquals(null, MergeMath.stack(100, 100, 100, 0))
    }

    @Test
    fun defaultStackPlacementCentresEachImageInItsSlot() {
        val layout = MergeMath.stack(1000, 2000, 800, 600)!! // 800 x 2216, top 1600, gap 16, bottom 600
        val placement = MergeMath.defaultStackPlacement(layout)
        assertEquals(0.5f, placement.top.xFrac, 0.001f)
        assertEquals(1f, placement.top.widthFrac, 0.001f)
        assertEquals(800f / 2216f, placement.top.yFrac, 0.001f)
        assertEquals(0.5f, placement.bottom.xFrac, 0.001f)
        assertEquals(1f, placement.bottom.widthFrac, 0.001f)
        assertEquals(1916f / 2216f, placement.bottom.yFrac, 0.001f)
    }

    @Test
    fun stackRectsMatchTheUnmodifiedStackLayout() {
        val layout = MergeMath.stack(1000, 2000, 800, 600)!!
        val rects = MergeMath.stackRects(
            layout, 1000, 2000, 800, 600, MergeMath.defaultStackPlacement(layout)
        )
        assertEquals(800, rects.sheetWidth)
        assertEquals(2216, rects.sheetHeight)
        assertEquals(0f, rects.top.left, 0.01f)
        assertEquals(0f, rects.top.top, 0.01f)
        assertEquals(800f, rects.top.width, 0.01f)
        assertEquals(1600f, rects.top.height, 0.01f)
        assertEquals(0f, rects.bottom.left, 0.01f)
        assertEquals(1616f, rects.bottom.top, 0.01f)
        assertEquals(800f, rects.bottom.width, 0.01f)
        assertEquals(600f, rects.bottom.height, 0.01f)
    }

    @Test
    fun shrinkingAnImageCentresItInPlace() {
        val layout = MergeMath.stack(1000, 2000, 800, 600)!!
        val base = MergeMath.defaultStackPlacement(layout)
        val placement = base.copy(top = base.top.copy(widthFrac = 0.5f))
        val rects = MergeMath.stackRects(layout, 1000, 2000, 800, 600, placement)
        // Half width 400, half height 800; centre stays at (400, 800) in the 800x2216 sheet.
        assertEquals(200f, rects.top.left, 0.01f)
        assertEquals(400f, rects.top.top, 0.01f)
        assertEquals(400f, rects.top.width, 0.01f)
        assertEquals(800f, rects.top.height, 0.01f)
    }

    @Test
    fun stackedDragMovesTheImageAndClampsInsideTheSheet() {
        val start = StackImagePlacement(0.5f, 800f / 2216f, 1f)
        val moved = MergeMath.transformedStack(start, 1000, 2000, 0f, 200f, 1f, 800, 2216, 1f)
        // Full-width image cannot move sideways; it slides down by 200 sheet pixels.
        assertEquals(0.5f, moved.xFrac, 0.001f)
        assertEquals(1000f / 2216f, moved.yFrac, 0.001f)
        val far = MergeMath.transformedStack(start, 1000, 2000, 5000f, 5000f, 1f, 800, 2216, 1f)
        assertEquals(1f - 800f / 2216f, far.yFrac, 0.001f)
        val back = MergeMath.transformedStack(start, 1000, 2000, -5000f, -5000f, 1f, 800, 2216, 1f)
        assertEquals(800f / 2216f, back.yFrac, 0.001f)
    }

    @Test
    fun stackedDragUsesTheViewScale() {
        // View at half scale: 50 view pixels equal 100 sheet pixels.
        val start = StackImagePlacement(0.5f, 800f / 2216f, 0.5f)
        val moved = MergeMath.transformedStack(start, 1000, 2000, 50f, 0f, 1f, 800, 2216, 0.5f)
        assertEquals(0.5f + 100f / 800f, moved.xFrac, 0.001f)
        assertEquals(800f / 2216f, moved.yFrac, 0.001f)
    }

    @Test
    fun stackedPinchScalesWithinRange() {
        val start = StackImagePlacement(0.5f, 0.5f, 1f)
        assertEquals(
            0.5f,
            MergeMath.transformedStack(start, 1000, 2000, 0f, 0f, 0.5f, 800, 2216, 1f).widthFrac,
            0.001f
        )
        assertEquals(
            0.25f,
            MergeMath.transformedStack(start, 1000, 2000, 0f, 0f, 0.01f, 800, 2216, 1f).widthFrac,
            0.001f
        )
        assertEquals(
            1f,
            MergeMath.transformedStack(start, 1000, 2000, 0f, 0f, 5f, 800, 2216, 1f).widthFrac,
            0.001f
        )
    }
}
