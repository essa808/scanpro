package com.essa.scanpro.signature

import com.essa.scanpro.data.SignatureOverlayData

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
        val width = data.widthFrac * pageWidth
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
}
