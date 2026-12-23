package com.essa.scanpro.imaging

import com.essa.scanpro.signature.OverlayMath
import kotlin.math.min

/** Where the top page sits on the base page, as fractions of the base page. */
data class MergePlacement(
    val xFrac: Float = 0.5f,
    val yFrac: Float = 0.5f,
    val widthFrac: Float = 0.6f
)

/** The top image's destination box, in base-page or view pixels depending on the caller. */
data class MergeRect(
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float
)

object MergeMath {

    const val MIN_WIDTH_FRAC = 0.1f
    const val MAX_WIDTH_FRAC = 0.9f

    /**
     * Destination box of the top image inside the base page, in base-page pixels. Like the
     * signature overlay, the width is keyed off the shorter page side so a turned page keeps the
     * image's physical size.
     */
    fun rect(
        placement: MergePlacement,
        pageWidth: Int,
        pageHeight: Int,
        topWidth: Int,
        topHeight: Int
    ): MergeRect {
        val width = placement.widthFrac * min(pageWidth, pageHeight)
        val height = if (topWidth > 0) width * topHeight / topWidth else width
        return MergeRect(
            left = placement.xFrac * pageWidth - width / 2f,
            top = placement.yFrac * pageHeight - height / 2f,
            width = width,
            height = height
        )
    }

    /** Same box mapped into an ImageView showing the base bitmap centre-inside. */
    fun viewRect(
        placement: MergePlacement,
        pageWidth: Int,
        pageHeight: Int,
        topWidth: Int,
        topHeight: Int,
        viewWidth: Int,
        viewHeight: Int
    ): MergeRect {
        val box = rect(placement, pageWidth, pageHeight, topWidth, topHeight)
        val fit = OverlayMath.viewFit(pageWidth, pageHeight, viewWidth, viewHeight)
        return MergeRect(
            left = box.left * fit.scale + fit.offsetX,
            top = box.top * fit.scale + fit.offsetY,
            width = box.width * fit.scale,
            height = box.height * fit.scale
        )
    }

    /**
     * Applies a finger gesture measured in view pixels: [dxPx]/[dyPx] is the drag and [scale]
     * the pinch factor. The whole box stays on the page and the width stays in the range the
     * preview allows, mirroring the signature overlay's gesture contract.
     */
    fun transformed(
        placement: MergePlacement,
        dxPx: Float,
        dyPx: Float,
        scale: Float,
        pageWidth: Int,
        pageHeight: Int,
        topWidth: Int,
        topHeight: Int,
        viewWidth: Int,
        viewHeight: Int
    ): MergePlacement {
        if (pageWidth <= 0 || pageHeight <= 0) return placement
        val fit = OverlayMath.viewFit(pageWidth, pageHeight, viewWidth, viewHeight)
        val widthFrac =
            (placement.widthFrac * scale).coerceIn(MIN_WIDTH_FRAC, MAX_WIDTH_FRAC)
        val boxWidth = widthFrac * min(pageWidth, pageHeight)
        val boxHeight = if (topWidth > 0) boxWidth * topHeight / topWidth else boxWidth
        val halfX = boxWidth / (2f * pageWidth)
        val halfY = boxHeight / (2f * pageHeight)
        val x = placement.xFrac + dxPx / (pageWidth * fit.scale)
        val y = placement.yFrac + dyPx / (pageHeight * fit.scale)
        return MergePlacement(
            xFrac = clampAxis(x, halfX),
            yFrac = clampAxis(y, halfY),
            widthFrac = widthFrac
        )
    }

    private fun clampAxis(value: Float, half: Float): Float =
        value.coerceIn(min(half, 1f - half), if (half > 0.5f) half else 1f - half)
}
