package com.essa.scanpro.imaging

import com.essa.scanpro.signature.OverlayMath
import kotlin.math.min
import kotlin.math.roundToInt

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

/** Vertical stack sheet: two images share one width, one above the other with a small gap. */
data class StackLayout(
    val width: Int,
    val height: Int,
    val gap: Int,
    val topHeight: Int,
    val bottomHeight: Int
) {
    val topRect: MergeRect
        get() = MergeRect(0f, 0f, width.toFloat(), topHeight.toFloat())
    val bottomRect: MergeRect
        get() = MergeRect(0f, (topHeight + gap).toFloat(), width.toFloat(), bottomHeight.toFloat())
}

/** Where one image sits on the stacked sheet, as fractions of the sheet. */
data class StackImagePlacement(
    val xFrac: Float = 0.5f,
    val yFrac: Float = 0.5f,
    val widthFrac: Float = 1f
)

/** Both images' placements on the stacked sheet. */
data class StackPlacement(
    val top: StackImagePlacement = StackImagePlacement(),
    val bottom: StackImagePlacement = StackImagePlacement()
)

/** Final destination boxes of both images on the stacked sheet, in sheet pixels. */
data class StackRects(
    val sheetWidth: Int,
    val sheetHeight: Int,
    val top: MergeRect,
    val bottom: MergeRect
)

object MergeMath {

    const val MIN_WIDTH_FRAC = 0.1f
    const val MAX_WIDTH_FRAC = 0.9f
    const val MIN_STACK_WIDTH_FRAC = 0.25f
    const val MAX_STACK_WIDTH_FRAC = 1f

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

    /**
     * Stacks two images vertically on one white sheet: the narrower image sets the sheet width,
     * the wider one is scaled down to it with its aspect kept, and a 2% gap separates them.
     * Returns null when either size is unusable.
     */
    fun stack(topWidth: Int, topHeight: Int, bottomWidth: Int, bottomHeight: Int): StackLayout? {
        if (topWidth <= 0 || topHeight <= 0 || bottomWidth <= 0 || bottomHeight <= 0) return null
        val width = min(topWidth, bottomWidth)
        val scaledTop = (topHeight.toDouble() * width / topWidth).roundToInt().coerceAtLeast(1)
        val scaledBottom = (bottomHeight.toDouble() * width / bottomWidth).roundToInt().coerceAtLeast(1)
        val gap = (width / 50f).roundToInt()
        return StackLayout(
            width = width,
            height = scaledTop + gap + scaledBottom,
            gap = gap,
            topHeight = scaledTop,
            bottomHeight = scaledBottom
        )
    }

    /** Each image centred in its own slot at full sheet width: the unmodified stack layout. */
    fun defaultStackPlacement(layout: StackLayout): StackPlacement {
        require(layout.width > 0 && layout.height > 0) { "invalid stack layout" }
        val height = layout.height.toFloat()
        return StackPlacement(
            top = StackImagePlacement(
                xFrac = 0.5f,
                yFrac = (layout.topHeight / 2f) / height,
                widthFrac = 1f
            ),
            bottom = StackImagePlacement(
                xFrac = 0.5f,
                yFrac = (layout.topHeight + layout.gap + layout.bottomHeight / 2f) / height,
                widthFrac = 1f
            )
        )
    }

    /**
     * Destination boxes of both images on the stacked sheet. Unlike the overlay, width is keyed
     * off the sheet width, so [StackImagePlacement.widthFrac] is a fraction of the whole sheet.
     */
    fun stackRects(
        layout: StackLayout,
        topWidth: Int,
        topHeight: Int,
        bottomWidth: Int,
        bottomHeight: Int,
        placement: StackPlacement
    ): StackRects {
        val sheetWidth = layout.width.toFloat()
        val sheetHeight = layout.height.toFloat()
        return StackRects(
            sheetWidth = layout.width,
            sheetHeight = layout.height,
            top = stackRect(placement.top, sheetWidth, sheetHeight, topWidth, topHeight),
            bottom = stackRect(placement.bottom, sheetWidth, sheetHeight, bottomWidth, bottomHeight)
        )
    }

    private fun stackRect(
        image: StackImagePlacement,
        sheetWidth: Float,
        sheetHeight: Float,
        imageWidth: Int,
        imageHeight: Int
    ): MergeRect {
        val width = image.widthFrac * sheetWidth
        val height = if (imageWidth > 0) width * imageHeight / imageWidth else width
        return MergeRect(
            left = image.xFrac * sheetWidth - width / 2f,
            top = image.yFrac * sheetHeight - height / 2f,
            width = width,
            height = height
        )
    }

    /**
     * Applies a finger gesture to one stacked image: [dxPx]/[dyPx] is the drag in view pixels and
     * [scale] the pinch factor; [viewScale] converts view pixels to sheet pixels (the preview is
     * fitted into the screen). The image stays inside the sheet and its width in the allowed
     * range, mirroring the overlay's gesture contract.
     */
    fun transformedStack(
        start: StackImagePlacement,
        imageWidth: Int,
        imageHeight: Int,
        dxPx: Float,
        dyPx: Float,
        scale: Float,
        sheetWidth: Int,
        sheetHeight: Int,
        viewScale: Float
    ): StackImagePlacement {
        if (sheetWidth <= 0 || sheetHeight <= 0 || viewScale <= 0f) return start
        val widthFrac = (start.widthFrac * scale)
            .coerceIn(MIN_STACK_WIDTH_FRAC, MAX_STACK_WIDTH_FRAC)
        val boxWidth = widthFrac * sheetWidth
        val boxHeight = if (imageWidth > 0) boxWidth * imageHeight / imageWidth else boxWidth
        val halfX = boxWidth / (2f * sheetWidth)
        val halfY = boxHeight / (2f * sheetHeight)
        val x = start.xFrac + dxPx / (sheetWidth * viewScale)
        val y = start.yFrac + dyPx / (sheetHeight * viewScale)
        return StackImagePlacement(
            xFrac = clampAxis(x, halfX),
            yFrac = clampAxis(y, halfY),
            widthFrac = widthFrac
        )
    }
}
