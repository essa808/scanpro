package com.essa.scanpro.signature

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

class SignatureCanvasView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private companion object {
        /** The saved PNG is 2x the view's pixels so thin strokes survive print scaling. */
        const val RASTER_SCALE = 2f
    }

    private val path = Path()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK
        style = Paint.Style.STROKE
        strokeWidth = 4f * resources.displayMetrics.density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    fun clear() {
        path.reset()
        invalidate()
    }

    fun setStrokeColor(color: Int) {
        paint.color = color
    }

    /**
     * The drawn ink only, padded by half a stroke: the view itself is mostly empty space, and
     * saving that would scale the overlay down and push it off-centre on the page.
     *
     * Rasterised at [RASTER_SCALE] so the PNG still carries stroke detail when the page is
     * rendered at print resolution and the stamp is scaled up.
     */
    fun toBitmap(): Bitmap {
        val bounds = RectF()
        path.computeBounds(bounds, true)
        val pad = paint.strokeWidth / 2f + 1f
        val left = max(0f, bounds.left - pad)
        val top = max(0f, bounds.top - pad)
        val right = min(width.toFloat(), bounds.right + pad)
        val bottom = min(height.toFloat(), bounds.bottom + pad)
        if (path.isEmpty || right <= left || bottom <= top) {
            // An empty canvas still has to yield a valid PNG; 1x1 transparent is the cheapest.
            return Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        }
        val bitmap = Bitmap.createBitmap(
            ((right - left) * RASTER_SCALE).roundToInt().coerceAtLeast(1),
            ((bottom - top) * RASTER_SCALE).roundToInt().coerceAtLeast(1),
            Bitmap.Config.ARGB_8888
        )
        val canvas = Canvas(bitmap)
        canvas.scale(RASTER_SCALE, RASTER_SCALE)
        canvas.translate(-left, -top)
        canvas.drawPath(path, paint)
        return bitmap
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawPath(path, paint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> path.moveTo(event.x, event.y)
            MotionEvent.ACTION_MOVE -> path.lineTo(event.x, event.y)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> path.lineTo(event.x, event.y)
        }
        invalidate()
        return true
    }
}
