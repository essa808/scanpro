package com.essa.scanpro.ui.review

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.recyclerview.widget.RecyclerView
import com.essa.scanpro.data.PageCodecs
import com.essa.scanpro.data.SignatureOverlayData
import com.essa.scanpro.data.StoragePaths
import com.essa.scanpro.data.db.PageEntity
import com.essa.scanpro.databinding.ItemPageBinding
import com.essa.scanpro.imaging.ImageOps
import com.essa.scanpro.imaging.PageRenderer
import com.essa.scanpro.signature.OverlayMath
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.hypot
import kotlin.math.roundToInt

class ReviewPagerAdapter : RecyclerView.Adapter<ReviewPagerAdapter.PageHolder>() {

    /** Where a finger drag or pinch ended, so the activity can persist the placement. */
    var onSignaturePlaced: ((pageId: String, placement: SignatureOverlayData) -> Unit)? = null

    /** A tap on the signature without a drag, used to bring back its placement controls. */
    var onSignatureTapped: (() -> Unit)? = null

    private val items = mutableListOf<PageEntity>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    fun submit(list: List<PageEntity>) {
        items.clear()
        items.addAll(list)
        notifyDataSetChanged()
    }

    fun itemAt(position: Int): PageEntity? = items.getOrNull(position)

    fun pageCount(): Int = items.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PageHolder {
        val binding = ItemPageBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        val holder = PageHolder(binding)
        // The root sees every touch first: only touches that start on the signature are claimed.
        binding.root.setOnTouchListener(holder)
        binding.pageImage.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            holder.positionOverlay()
        }
        return holder
    }

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: PageHolder, position: Int) {
        val page = items[position]
        holder.binding.pageImage.tag = page.id
        holder.binding.pageImage.setImageBitmap(null)
        holder.binding.signatureOverlay.setImageBitmap(null)
        holder.binding.signatureOverlay.visibility = View.GONE
        holder.clearPage()
        // A recycled holder may still be decoding the previous page: drop that work so the
        // renderer never holds several full-size bitmaps for one view.
        holder.renderJob?.cancel()
        val context = holder.binding.root.context
        holder.renderJob = scope.launch {
            val composed = withContext(Dispatchers.IO) {
                // The preview keeps the signature as a separate view so gestures stay cheap.
                val rendered = PageRenderer.render(context, page, 1600, includeSignature = false)
                val overlay = if (rendered != null) PageCodecs.decodeSignature(page.signature) else null
                val signature = overlay?.let { data ->
                    val file = StoragePaths(context.filesDir).signatureFile(data.fileName)
                    // Same trim as PageRenderer, so the preview box and the PDF stamp match.
                    BitmapFactory.decodeFile(file.absolutePath)
                        ?.let(ImageOps::trimTransparent)
                }
                val result = if (rendered != null) Composed(rendered, overlay, signature) else null
                // Cancellation lands here, after the decode: recycle instead of leaking it.
                if (!isActive) {
                    result?.recycle()
                    null
                } else {
                    result
                }
            } ?: return@launch
            // The holder may have been rebound while we were decoding.
            if (holder.binding.pageImage.tag == page.id) {
                holder.show(page, composed.page, composed.overlay, composed.signature)
            } else {
                composed.recycle()
            }
        }
    }

    override fun onViewRecycled(holder: PageHolder) {
        holder.renderJob?.cancel()
        holder.renderJob = null
        holder.clearPage()
        holder.binding.pageImage.setImageBitmap(null)
        holder.binding.signatureOverlay.setImageBitmap(null)
        holder.binding.signatureOverlay.visibility = View.GONE
        super.onViewRecycled(holder)
    }

    override fun onDetachedFromRecyclerView(recyclerView: RecyclerView) {
        scope.cancel()
        super.onDetachedFromRecyclerView(recyclerView)
    }

    private class Composed(
        val page: Bitmap,
        val overlay: SignatureOverlayData?,
        val signature: Bitmap?
    ) {
        fun recycle() {
            page.recycle()
            signature?.recycle()
        }
    }

    inner class PageHolder(val binding: ItemPageBinding) :
        RecyclerView.ViewHolder(binding.root), View.OnTouchListener {

        var renderJob: Job? = null

        private var pageId: String? = null
        private var overlay: SignatureOverlayData? = null
        private var pageWidth = 0
        private var pageHeight = 0
        private var signatureWidth = 0
        private var signatureHeight = 0

        // Gesture bookkeeping, all in root-local pixels (the root never moves).
        private var dragging = false
        private var moved = false
        private var startOverlay: SignatureOverlayData? = null
        private var downX = 0f
        private var downY = 0f
        private var pinchSpan = 0f
        private var pinching = false
        private var pinchFrozen = false
        private val touchSlop =
            ViewConfiguration.get(binding.root.context).scaledTouchSlop.toFloat()

        fun show(
            page: PageEntity,
            bitmap: Bitmap,
            data: SignatureOverlayData?,
            signature: Bitmap?
        ) {
            pageId = page.id
            pageWidth = bitmap.width
            pageHeight = bitmap.height
            binding.pageImage.setImageBitmap(bitmap)
            if (data == null || signature == null) {
                binding.signatureOverlay.visibility = View.GONE
                signature?.recycle()
                return
            }
            overlay = data
            signatureWidth = signature.width
            signatureHeight = signature.height
            binding.signatureOverlay.setImageBitmap(signature)
            binding.signatureOverlay.colorFilter = if (data.color != 0) {
                PorterDuffColorFilter(data.color, PorterDuff.Mode.SRC_IN)
            } else null
            binding.signatureOverlay.rotation = data.rotation
            positionOverlay()
        }

        fun clearPage() {
            pageId = null
            overlay = null
            pageWidth = 0
            pageHeight = 0
            signatureWidth = 0
            signatureHeight = 0
            dragging = false
            startOverlay = null
        }

        /** Places the overlay view exactly where the renderer would stamp the signature. */
        fun positionOverlay() {
            val data = overlay
            val view = binding.signatureOverlay
            if (data == null || pageWidth <= 0 || signatureWidth <= 0) {
                if (data == null) view.visibility = View.GONE
                return
            }
            val viewWidth = binding.pageImage.width
            val viewHeight = binding.pageImage.height
            if (viewWidth <= 0 || viewHeight <= 0) return
            val placement = OverlayMath.viewPlacement(
                data,
                pageWidth,
                pageHeight,
                signatureWidth,
                signatureHeight,
                viewWidth,
                viewHeight
            )
            val params = (view.layoutParams as FrameLayout.LayoutParams).apply {
                // TOP|START would mirror in this RTL app and ignore leftMargin; pin absolute left.
                gravity = Gravity.TOP or Gravity.LEFT
                width = placement.width.roundToInt().coerceAtLeast(1)
                height = placement.height.roundToInt().coerceAtLeast(1)
                leftMargin = (placement.centerX - placement.width / 2f).roundToInt()
                topMargin = (placement.centerY - placement.height / 2f).roundToInt()
            }
            view.layoutParams = params
            view.translationX = 0f
            view.translationY = 0f
            view.scaleX = 1f
            view.scaleY = 1f
            view.rotation = data.rotation
            view.visibility = View.VISIBLE
        }

        override fun onTouch(v: View, event: MotionEvent): Boolean {
            val data = overlay ?: return false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    val box = overlayBox(data) ?: return false
                    if (!box.contains(event.x, event.y)) return false
                    startGesture(event)
                    return true
                }
                MotionEvent.ACTION_POINTER_DOWN -> {
                    if (!dragging) return false
                    moved = true
                    pinching = true
                    pinchSpan = span(event)
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!dragging) return false
                    if (pinching && event.pointerCount >= 2 && pinchSpan > 0f) {
                        val factor = span(event) / pinchSpan
                        val base = startOverlay ?: data
                        val widthFrac = (base.widthFrac * factor).coerceIn(0.1f, 0.9f)
                        val scale = widthFrac / base.widthFrac
                        binding.signatureOverlay.scaleX = scale
                        binding.signatureOverlay.scaleY = scale
                        moved = true
                    } else if (!pinching && !pinchFrozen) {
                        val dx = event.x - downX
                        val dy = event.y - downY
                        if (hypot(dx, dy) > touchSlop) moved = true
                        binding.signatureOverlay.translationX = dx
                        binding.signatureOverlay.translationY = dy
                    }
                    return true
                }
                MotionEvent.ACTION_POINTER_UP -> {
                    if (dragging) {
                        // Freeze: the remaining finger would otherwise jump the overlay.
                        pinching = false
                        pinchFrozen = true
                    }
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    val dragged = moved
                    if (dragging && dragged) commitGesture()
                    resetGesture(v)
                    if (!dragged) onSignatureTapped?.invoke()
                    return true
                }
                MotionEvent.ACTION_CANCEL -> {
                    if (dragging && moved) commitGesture()
                    resetGesture(v)
                    return true
                }
            }
            return false
        }

        private fun startGesture(event: MotionEvent) {
            dragging = true
            moved = false
            startOverlay = overlay
            downX = event.x
            downY = event.y
            pinchSpan = 0f
            pinching = false
            pinchFrozen = false
            binding.signatureOverlay.translationX = 0f
            binding.signatureOverlay.translationY = 0f
            binding.signatureOverlay.scaleX = 1f
            binding.signatureOverlay.scaleY = 1f
            // Without this the pager would steal every horizontal drag as a page turn.
            binding.root.parent?.requestDisallowInterceptTouchEvent(true)
        }

        private fun resetGesture(v: View) {
            dragging = false
            moved = false
            startOverlay = null
            pinching = false
            pinchFrozen = false
            v.parent?.requestDisallowInterceptTouchEvent(false)
        }

        private fun commitGesture() {
            val base = startOverlay ?: return
            val id = pageId ?: return
            val viewWidth = binding.pageImage.width
            val viewHeight = binding.pageImage.height
            if (viewWidth <= 0 || viewHeight <= 0 || pageWidth <= 0) return
            val placed = OverlayMath.transformed(
                base,
                binding.signatureOverlay.translationX,
                binding.signatureOverlay.translationY,
                binding.signatureOverlay.scaleX,
                pageWidth,
                pageHeight,
                signatureWidth,
                signatureHeight,
                viewWidth,
                viewHeight
            )
            onSignaturePlaced?.invoke(id, placed)
        }

        /** The overlay's current box in root coordinates, used to decide who owns a touch. */
        private fun overlayBox(data: SignatureOverlayData): RectF? {
            val viewWidth = binding.pageImage.width
            val viewHeight = binding.pageImage.height
            if (viewWidth <= 0 || viewHeight <= 0 || pageWidth <= 0 || signatureWidth <= 0) return null
            val placement = OverlayMath.viewPlacement(
                data,
                pageWidth,
                pageHeight,
                signatureWidth,
                signatureHeight,
                viewWidth,
                viewHeight
            )
            return RectF(
                placement.centerX - placement.width / 2f,
                placement.centerY - placement.height / 2f,
                placement.centerX + placement.width / 2f,
                placement.centerY + placement.height / 2f
            )
        }

        private fun span(event: MotionEvent): Float {
            if (event.pointerCount < 2) return 0f
            return hypot(event.getX(0) - event.getX(1), event.getY(0) - event.getY(1))
        }
    }
}
