package com.essa.scanpro.imaging

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import com.essa.scanpro.data.FilterType

object Filters {

    /**
     * Applies [type] to [source]. Callers must not recycle the input when [type] is
     * [FilterType.ORIGINAL], because the input itself is returned in that case.
     */
    fun apply(source: Bitmap, type: FilterType): Bitmap = when (type) {
        FilterType.ORIGINAL -> source
        FilterType.GRAY -> applyColorMatrix(source, ColorMatrix().apply { setSaturation(0f) })
        FilterType.AUTO -> applyColorMatrix(source, contrastBrightness(1.25f, 8f))
        FilterType.LIGHTEN -> applyColorMatrix(source, contrastBrightness(1.05f, 28f))
        FilterType.BW -> binarize(source, 140)
    }

    private fun contrastBrightness(contrast: Float, brightness: Float): ColorMatrix {
        val translate = (-0.5f * contrast + 0.5f) * 255f + brightness
        return ColorMatrix(
            floatArrayOf(
                contrast, 0f, 0f, 0f, translate,
                0f, contrast, 0f, 0f, translate,
                0f, 0f, contrast, 0f, translate,
                0f, 0f, 0f, 1f, 0f
            )
        )
    }

    private fun applyColorMatrix(source: Bitmap, matrix: ColorMatrix): Bitmap {
        val output = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(matrix)
        }
        canvas.drawBitmap(source, 0f, 0f, paint)
        return output
    }

    private fun binarize(source: Bitmap, threshold: Int): Bitmap {
        val width = source.width
        val height = source.height
        val pixels = IntArray(width * height)
        source.getPixels(pixels, 0, width, 0, 0, width, height)
        for (index in pixels.indices) {
            val pixel = pixels[index]
            val red = (pixel shr 16) and 0xFF
            val green = (pixel shr 8) and 0xFF
            val blue = pixel and 0xFF
            val luminance = (red * 299 + green * 587 + blue * 114) / 1000
            pixels[index] = if (luminance < threshold) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
        }
        return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
    }
}
