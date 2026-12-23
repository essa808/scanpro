package com.essa.scanpro.imaging

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF

object MergeComposer {

    /**
     * Draws [top] over [base] at [placement] and returns the composite as a new bitmap, or null
     * if the copy could not be allocated. Both inputs stay owned by the caller.
     */
    fun compose(base: Bitmap, top: Bitmap, placement: MergePlacement): Bitmap? {
        val result = base.copy(Bitmap.Config.ARGB_8888, true) ?: return null
        val rect = MergeMath.rect(placement, result.width, result.height, top.width, top.height)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        Canvas(result).drawBitmap(
            top,
            null,
            RectF(rect.left, rect.top, rect.left + rect.width, rect.top + rect.height),
            paint
        )
        return result
    }
}
