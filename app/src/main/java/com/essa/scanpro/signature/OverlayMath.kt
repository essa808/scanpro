package com.essa.scanpro.signature

import com.essa.scanpro.data.SignatureOverlayData
import kotlin.math.min

data class OverlayPlacement(
    val centerX: Float,
    val centerY: Float,
    val width: Float,
    val height: Float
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
}
