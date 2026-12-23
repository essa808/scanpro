package com.essa.scanpro.imaging

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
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

    /**
     * Draws [top] above [bottom] on one white sheet at [MergeMath.stack]'s layout, or at the
     * caller's [placement] on that sheet, or returns null when the layout is invalid or the sheet
     * could not be allocated.
     */
    fun composeStacked(
        top: Bitmap,
        bottom: Bitmap,
        placement: StackPlacement? = null
    ): Bitmap? {
        val layout = MergeMath.stack(top.width, top.height, bottom.width, bottom.height)
            ?: return null
        val chosen = placement ?: MergeMath.defaultStackPlacement(layout)
        val rects = MergeMath.stackRects(
            layout, top.width, top.height, bottom.width, bottom.height, chosen
        )
        val result = try {
            Bitmap.createBitmap(layout.width, layout.height, Bitmap.Config.ARGB_8888)
        } catch (error: Throwable) {
            return null
        }
        val canvas = Canvas(result)
        canvas.drawColor(Color.WHITE)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        val topRect = rects.top
        canvas.drawBitmap(
            top,
            null,
            RectF(topRect.left, topRect.top, topRect.left + topRect.width, topRect.top + topRect.height),
            paint
        )
        val bottomRect = rects.bottom
        canvas.drawBitmap(
            bottom,
            null,
            RectF(
                bottomRect.left,
                bottomRect.top,
                bottomRect.left + bottomRect.width,
                bottomRect.top + bottomRect.height
            ),
            paint
        )
        return result
    }
}
