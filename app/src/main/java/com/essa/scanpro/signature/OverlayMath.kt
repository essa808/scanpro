package com.essa.scanpro.signature

import com.essa.scanpro.data.SignatureOverlayData
import kotlin.math.min

data class OverlayPlacement(
    val centerX: Float,
    val centerY: Float,
    val width: Float,
    val height: Float
)

/** How a page bitmap is drawn centre-inside its view, in view pixels. */
data class ViewFit(
    val scale: Float,
    val offsetX: Float,
    val offsetY: Float
)

object OverlayMath {

    fun placement(
        data: SignatureOverlayData,
        pageWidth: Int,
        pageHeight: Int,
        signatureWidth: Int,
        signatureHeight: Int
    ): OverlayPlacement {
        // Keyed off the shorter side so a turned page keeps the signature's physical size.
        val width = data.widthFrac * min(pageWidth, pageHeight)
        val height = if (signatureWidth > 0) {
            width * signatureHeight / signatureWidth
        } else {
            width
        }
        return OverlayPlacement(
            centerX = data.xFrac * pageWidth,
            centerY = data.yFrac * pageHeight,
            width = width,
            height = height
        )
    }

    fun clampFractions(x: Float, y: Float): Pair<Float, Float> =
        x.coerceIn(0f, 1f) to y.coerceIn(0f, 1f)

    fun rotated(data: SignatureOverlayData): SignatureOverlayData =
        data.copy(xFrac = 1f - data.yFrac, yFrac = data.xFrac, rotation = data.rotation + 90f)

    /** Mirrors an ImageView's centre-inside mapping so the preview overlay lines up exactly. */
    fun viewFit(pageWidth: Int, pageHeight: Int, viewWidth: Int, viewHeight: Int): ViewFit {
        if (pageWidth <= 0 || pageHeight <= 0) return ViewFit(1f, 0f, 0f)
        val scale = min(viewWidth.toFloat() / pageWidth, viewHeight.toFloat() / pageHeight)
        val offsetX = (viewWidth - pageWidth * scale) / 2f
        val offsetY = (viewHeight - pageHeight * scale) / 2f
        return ViewFit(scale, offsetX, offsetY)
    }

    fun viewPlacement(
        data: SignatureOverlayData,
        pageWidth: Int,
        pageHeight: Int,
        signatureWidth: Int,
        signatureHeight: Int,
        viewWidth: Int,
        viewHeight: Int
    ): OverlayPlacement {
        val page = placement(data, pageWidth, pageHeight, signatureWidth, signatureHeight)
        val fit = viewFit(pageWidth, pageHeight, viewWidth, viewHeight)
        return OverlayPlacement(
            centerX = page.centerX * fit.scale + fit.offsetX,
            centerY = page.centerY * fit.scale + fit.offsetY,
            width = page.width * fit.scale,
            height = page.height * fit.scale
        )
    }

    /**
     * Applies a finger gesture measured in view pixels: [dxPx]/[dyPx] is the drag and [scale]
     * the pinch factor. The whole box is kept on the page, and the width stays within the range
     * the on-screen buttons allow.
     */
    fun transformed(
        data: SignatureOverlayData,
        dxPx: Float,
        dyPx: Float,
        scale: Float,
        pageWidth: Int,
        pageHeight: Int,
        signatureWidth: Int,
        signatureHeight: Int,
        viewWidth: Int,
        viewHeight: Int
    ): SignatureOverlayData {
        if (pageWidth <= 0 || pageHeight <= 0) return data
        val fit = viewFit(pageWidth, pageHeight, viewWidth, viewHeight)
        val widthFrac = (data.widthFrac * scale).coerceIn(0.1f, 0.9f)
        val boxWidth = widthFrac * min(pageWidth, pageHeight)
        // Height follows the signature's own aspect; a square fallback keeps corrupt data trappable.
        val boxHeight = if (signatureWidth > 0) {
            boxWidth * signatureHeight / signatureWidth
        } else {
            boxWidth
        }
        val halfX = boxWidth / (2f * pageWidth)
        val halfY = boxHeight / (2f * pageHeight)
        val x = data.xFrac + dxPx / (pageWidth * fit.scale)
        val y = data.yFrac + dyPx / (pageHeight * fit.scale)
        return data.copy(
            xFrac = clampAxis(x, halfX),
            yFrac = clampAxis(y, halfY),
            widthFrac = widthFrac
        )
    }

    private fun clampAxis(value: Float, half: Float): Float =
        value.coerceIn(min(half, 1f - half), maxValue(half))

    private fun maxValue(half: Float): Float = if (half > 0.5f) half else 1f - half
}
