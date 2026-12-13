package com.essa.scanpro.ui.review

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
import com.essa.scanpro.imaging.QuadPoint
import kotlin.math.hypot
import kotlin.math.min

class CropView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private var bitmap: Bitmap? = null
    private val quad = floatArrayOf(0.08f, 0.08f, 0.92f, 0.08f, 0.92f, 0.92f, 0.08f, 0.92f)
    private val imageRect = RectF()
    private var activeHandle = -1

    private val density = resources.displayMetrics.density
    private val handleRadius = 9f * density
    private val touchRadius = 36f * density

    private val dimPaint = Paint().apply { color = Color.argb(150, 0, 0, 0) }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 2f * density
    }
    private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }

    fun setBitmap(value: Bitmap) {
        bitmap = value
        activeHandle = -1
        updateImageRect()
        requestLayout()
        invalidate()
    }

    /**
     * Seeds the handles from normalised (0..1) corner fractions. Works before or after
     * [setBitmap]: the quad is stored in fractions, so no image rect is needed yet.
     */
    fun setInitialQuad(fractions: List<QuadPoint>) {
        if (fractions.size < 4) return
        for (i in 0 until 4) {
            quad[i * 2] = fractions[i].x
            quad[i * 2 + 1] = fractions[i].y
        }
        activeHandle = -1
        invalidate()
    }

    fun fractions(): List<QuadPoint> =
        (0 until 4).map { QuadPoint(quad[it * 2], quad[it * 2 + 1]) }

    private fun px(index: Int): Float = imageRect.left + quad[index * 2] * imageRect.width()

    private fun py(index: Int): Float = imageRect.top + quad[index * 2 + 1] * imageRect.height()

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        updateImageRect()
    }

    private fun updateImageRect() {
        val bmp = bitmap ?: return
        if (width == 0 || height == 0) return
        val scale = min(width / bmp.width.toFloat(), height / bmp.height.toFloat())
        val drawWidth = bmp.width * scale
        val drawHeight = bmp.height * scale
        imageRect.set(
            (width - drawWidth) / 2f,
            (height - drawHeight) / 2f,
            (width + drawWidth) / 2f,
            (height + drawHeight) / 2f
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val bmp = bitmap ?: return
        canvas.drawBitmap(bmp, null, imageRect, null)

        val path = Path().apply {
            fillType = Path.FillType.EVEN_ODD
            addRect(0f, 0f, width.toFloat(), height.toFloat(), Path.Direction.CW)
            moveTo(px(0), py(0))
            for (i in 1 until 4) lineTo(px(i), py(i))
            close()
        }
        canvas.drawPath(path, dimPaint)

        val border = Path().apply {
            moveTo(px(0), py(0))
            for (i in 1 until 4) lineTo(px(i), py(i))
            close()
        }
        canvas.drawPath(border, linePaint)
        for (i in 0 until 4) canvas.drawCircle(px(i), py(i), handleRadius, handlePaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                activeHandle = findHandle(event.x, event.y)
                return activeHandle != -1
            }
            MotionEvent.ACTION_MOVE -> {
                if (activeHandle == -1) return false
                val fx = ((event.x - imageRect.left) / imageRect.width()).coerceIn(0f, 1f)
                val fy = ((event.y - imageRect.top) / imageRect.height()).coerceIn(0f, 1f)
                quad[activeHandle * 2] = fx
                quad[activeHandle * 2 + 1] = fy
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                activeHandle = -1
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun findHandle(x: Float, y: Float): Int {
        for (i in 0 until 4) {
            if (hypot((x - px(i)).toDouble(), (y - py(i)).toDouble()) <= touchRadius) return i
        }
        return -1
    }
}
