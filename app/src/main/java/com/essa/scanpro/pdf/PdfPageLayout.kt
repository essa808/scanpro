package com.essa.scanpro.pdf

import kotlin.math.max
import kotlin.math.min

/** Position and size, in PDF points, of an image placed on a page. */
data class ImageRect(val x: Float, val y: Float, val width: Float, val height: Float)

object PdfPageLayout {

    /** Largest rectangle with the image's aspect ratio that fits the page, centred. */
    fun fit(imageWidth: Int, imageHeight: Int, pageWidth: Float, pageHeight: Float): ImageRect {
        val scale = min(pageWidth / imageWidth, pageHeight / imageHeight)
        val width = imageWidth * scale
        val height = imageHeight * scale
        return ImageRect((pageWidth - width) / 2f, (pageHeight - height) / 2f, width, height)
    }

    /** Page sized to the image's aspect ratio, with the longest side matching A4's height. */
    fun autoPageSize(imageWidth: Int, imageHeight: Int): Pair<Float, Float> {
        val longest = max(imageWidth, imageHeight).toFloat()
        val scale = 842f / longest
        return imageWidth * scale to imageHeight * scale
    }
}
