package com.essa.scanpro.ui.review

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Region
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

    /** Dragging anywhere inside the frame moves the whole quad, so no touch is ever ignored. */
    private var panning = false
    private var panLastX = 0f
    private var panLastY = 0f

    private val density = resources.displayMetrics.density
    private val handleRadius = 11f * density
    private val touchRadius = 44f * density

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
    private val handleRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(180, 0, 0, 0)
        style = Paint.Style.FILL
    }

    fun setBitmap(value: Bitmap) {
        bitmap = value
        activeHandle = -1
        panning = false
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
        panning = false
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
        for (i in 0 until 4) {
            canvas.drawCircle(px(i), py(i), handleRadius + 2f * density, handleRingPaint)
            canvas.drawCircle(px(i), py(i), handleRadius, handlePaint)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                activeHandle = findHandle(event.x, event.y)
                panning = activeHandle == -1 && isInsideQuad(event.x, event.y)
                if (panning) {
                    panLastX = event.x
                    panLastY = event.y
                }
                return activeHandle != -1 || panning
            }
            MotionEvent.ACTION_MOVE -> {
                if (imageRect.width() <= 0f || imageRect.height() <= 0f) return false
                if (activeHandle != -1) {
                    quad[activeHandle * 2] =
                        ((event.x - imageRect.left) / imageRect.width()).coerceIn(0f, 1f)
                    quad[activeHandle * 2 + 1] =
                        ((event.y - imageRect.top) / imageRect.height()).coerceIn(0f, 1f)
                    invalidate()
                    return true
                }
                if (panning) {
                    val dx = (event.x - panLastX) / imageRect.width()
                    val dy = (event.y - panLastY) / imageRect.height()
                    var minX = 1f
                    var maxX = 0f
                    var minY = 1f
                    var maxY = 0f
                    for (i in 0 until 4) {
                        minX = min(minX, quad[i * 2])
                        maxX = kotlin.math.max(maxX, quad[i * 2])
                        minY = min(minY, quad[i * 2 + 1])
                        maxY = kotlin.math.max(maxY, quad[i * 2 + 1])
                    }
                    // Clamp the shift so the frame never leaves the image.
                    val shiftX = dx.coerceIn(-minX, 1f - maxX)
                    val shiftY = dy.coerceIn(-minY, 1f - maxY)
                    for (i in 0 until 4) {
                        quad[i * 2] += shiftX
                        quad[i * 2 + 1] += shiftY
                    }
                    panLastX = event.x
                    panLastY = event.y
                    invalidate()
                    return true
                }
                return false
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                activeHandle = -1
                panning = false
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

    private fun isInsideQuad(x: Float, y: Float): Boolean {
        val path = Path().apply {
            moveTo(px(0), py(0))
            for (i in 1 until 4) lineTo(px(i), py(i))
            close()
        }
        val region = Region()
        region.setPath(path, Region(0, 0, width, height))
        return region.contains(x.toInt(), y.toInt())
    }
}
