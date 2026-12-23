package com.essa.scanpro.ui.merge

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.essa.scanpro.R
import com.essa.scanpro.ScanProApp
import com.essa.scanpro.data.db.PageEntity
import com.essa.scanpro.databinding.ActivityMergeBinding
import com.essa.scanpro.imaging.MergeComposer
import com.essa.scanpro.imaging.MergeMath
import com.essa.scanpro.imaging.MergePlacement
import com.essa.scanpro.imaging.PageRenderer
import com.essa.scanpro.pdf.PdfExporter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Combines two pages into one: by default they are stacked vertically (one above the other) on a
 * single white sheet, or switched to overlay mode where the second page is dragged with one finger
 * and pinched with two over the first. Apply bakes them at print resolution. The base page's
 * signature payload survives, so its signature is still stamped above the merged result.
 */
class MergeActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_BASE_PAGE_ID = "base_page_id"
        private const val EXTRA_DOC_ID = "doc_id"
        private const val EXTRA_TOP_PAGE_ID = "top_page_id"

        const val MODE_STACK = "stack"
        const val MODE_OVERLAY = "overlay"

        fun newIntent(
            context: Context,
            documentId: String,
            basePageId: String,
            topPageId: String
        ): Intent = Intent(context, MergeActivity::class.java)
            .putExtra(EXTRA_DOC_ID, documentId)
            .putExtra(EXTRA_BASE_PAGE_ID, basePageId)
            .putExtra(EXTRA_TOP_PAGE_ID, topPageId)
    }

    private lateinit var binding: ActivityMergeBinding
    private val app by lazy { application as ScanProApp }

    private var basePage: PageEntity? = null
    private var topPage: PageEntity? = null
    private var baseBitmap: Bitmap? = null
    private var topBitmap: Bitmap? = null
    private var stackedPreview: Bitmap? = null
    private var composingStack = false
    private var mode = MODE_STACK
    private var baseWidth = 0
    private var baseHeight = 0
    private var topWidth = 0
    private var topHeight = 0
    private var placement = MergePlacement()

    private var dragging = false
    private var startPlacement: MergePlacement? = null
    private var downX = 0f
    private var downY = 0f
    private var pinchSpan = 0f
    private var pinching = false
    private var pinchFrozen = false

    private var merging = false
    private var previewDialog: AlertDialog? = null
    private var confirmDialog: AlertDialog? = null
    private var mergeDialog: AlertDialog? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMergeBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val documentId = intent.getStringExtra(EXTRA_DOC_ID)
        val baseId = intent.getStringExtra(EXTRA_BASE_PAGE_ID)
        val topId = intent.getStringExtra(EXTRA_TOP_PAGE_ID)
        if (documentId == null || baseId == null || topId == null) {
            finish()
            return
        }
        savedInstanceState?.let {
            placement = MergePlacement(
                it.getFloat("merge_x", placement.xFrac),
                it.getFloat("merge_y", placement.yFrac),
                it.getFloat("merge_w", placement.widthFrac)
            )
            mode = if (it.getString("merge_mode") == MODE_OVERLAY) MODE_OVERLAY else MODE_STACK
        }

        binding.btnCancelMerge.setOnClickListener { finish() }
        binding.btnApplyMerge.setOnClickListener { confirmMerge() }
        binding.mergeRoot.setOnTouchListener { v, event -> onTouch(v, event) }
        binding.baseImage.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> positionTop() }
        binding.modeGroup.check(
            if (mode == MODE_STACK) R.id.btnModeStack else R.id.btnModeOverlay
        )
        binding.modeGroup.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            when (checkedId) {
                R.id.btnModeStack -> setMode(MODE_STACK)
                R.id.btnModeOverlay -> setMode(MODE_OVERLAY)
            }
        }
        binding.txtMergeHint.setText(
            if (mode == MODE_STACK) R.string.merge_hint_stack else R.string.merge_hint_overlay
        )

        previewDialog = AlertDialog.Builder(this)
            .setMessage(R.string.merge_loading)
            .setCancelable(false)
            .create()
        previewDialog?.show()

        lifecycleScope.launch {
            val base = runCatching { app.repository.page(baseId) }.getOrNull()
            val top = runCatching { app.repository.page(topId) }.getOrNull()
            if (base == null || top == null) {
                previewDialog?.dismiss()
                previewDialog = null
                finish()
                return@launch
            }
            basePage = base
            topPage = top
            loadPreview(base, top)
        }
    }

    private suspend fun loadPreview(base: PageEntity, top: PageEntity) {
        val rendered = withContext(Dispatchers.IO) {
            val baseBitmap = PageRenderer.render(this@MergeActivity, base, 1600, includeSignature = false)
            if (baseBitmap == null) return@withContext null
            val topBitmap = PageRenderer.render(this@MergeActivity, top, 1600, includeSignature = false)
            if (topBitmap == null) {
                baseBitmap.recycle()
                return@withContext null
            }
            // The screen may be gone by the time the decode lands: recycle instead of leaking.
            if (!isActive) {
                baseBitmap.recycle()
                topBitmap.recycle()
                null
            } else {
                Pair(baseBitmap, topBitmap)
            }
        }
        previewDialog?.dismiss()
        previewDialog = null
        if (rendered == null) {
            if (!isFinishing && !isDestroyed) {
                Toast.makeText(this@MergeActivity, R.string.merge_failed, Toast.LENGTH_LONG).show()
                finish()
            }
            return
        }
        baseBitmap = rendered.first
        topBitmap = rendered.second
        baseWidth = rendered.first.width
        baseHeight = rendered.first.height
        topWidth = rendered.second.width
        topHeight = rendered.second.height
        applyMode()
    }

    private fun setMode(newMode: String) {
        if (mode == newMode) return
        mode = newMode
        applyMode()
    }

    /** Shows the hint and the preview matching the selected mode. */
    private fun applyMode() {
        val stacked = mode == MODE_STACK
        binding.txtMergeHint.setText(
            if (stacked) R.string.merge_hint_stack else R.string.merge_hint_overlay
        )
        if (stacked) showStackedPreview() else showOverlayPreview()
    }

    private fun showOverlayPreview() {
        val base = baseBitmap ?: return
        val top = topBitmap ?: return
        binding.baseImage.setImageBitmap(base)
        binding.topImage.setImageBitmap(top)
        binding.topImage.visibility = View.VISIBLE
        positionTop()
    }

    private fun showStackedPreview() {
        val base = baseBitmap ?: return
        val top = topBitmap ?: return
        stackedPreview?.let { preview ->
            binding.topImage.visibility = View.GONE
            binding.baseImage.setImageBitmap(preview)
            return
        }
        if (composingStack) return
        composingStack = true
        lifecycleScope.launch {
            val composed = withContext(Dispatchers.Default) {
                MergeComposer.composeStacked(base, top)
            }
            composingStack = false
            if (composed == null) {
                if (!isFinishing && !isDestroyed) {
                    Toast.makeText(this@MergeActivity, R.string.merge_failed, Toast.LENGTH_LONG)
                        .show()
                    binding.modeGroup.check(R.id.btnModeOverlay)
                }
                return@launch
            }
            if (isFinishing || isDestroyed) {
                composed.recycle()
                return@launch
            }
            stackedPreview = composed
            if (mode == MODE_STACK) {
                binding.topImage.visibility = View.GONE
                binding.baseImage.setImageBitmap(composed)
            }
        }
    }

    /** Places the top image exactly where the composer will draw it (overlay mode only). */
    private fun positionTop() {
        if (mode != MODE_OVERLAY) return
        if (baseWidth <= 0 || topWidth <= 0) return
        val viewWidth = binding.baseImage.width
        val viewHeight = binding.baseImage.height
        if (viewWidth <= 0 || viewHeight <= 0) return
        val rect = MergeMath.viewRect(
            placement,
            baseWidth,
            baseHeight,
            topWidth,
            topHeight,
            viewWidth,
            viewHeight
        )
        val view = binding.topImage
        val params = (view.layoutParams as FrameLayout.LayoutParams).apply {
            // TOP|START mirrors in this RTL app and ignores leftMargin; pin absolute left.
            gravity = Gravity.TOP or Gravity.LEFT
            width = rect.width.roundToInt().coerceAtLeast(1)
            height = rect.height.roundToInt().coerceAtLeast(1)
            leftMargin = rect.left.roundToInt()
            topMargin = rect.top.roundToInt()
        }
        view.layoutParams = params
        view.translationX = 0f
        view.translationY = 0f
        view.scaleX = 1f
        view.scaleY = 1f
        view.visibility = View.VISIBLE
    }

    private fun onTouch(v: View, event: MotionEvent): Boolean {
        if (mode != MODE_OVERLAY) return false
        if (baseWidth <= 0 || topWidth <= 0) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (merging) return false
                startGesture(event)
                return true
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (!dragging) return false
                pinching = true
                pinchSpan = span(event)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging) return false
                if (pinching && event.pointerCount >= 2 && pinchSpan > 0f) {
                    val factor = span(event) / pinchSpan
                    val base = startPlacement ?: placement
                    val widthFrac = (base.widthFrac * factor)
                        .coerceIn(MergeMath.MIN_WIDTH_FRAC, MergeMath.MAX_WIDTH_FRAC)
                    val scale = widthFrac / base.widthFrac
                    binding.topImage.scaleX = scale
                    binding.topImage.scaleY = scale
                } else if (!pinching && !pinchFrozen) {
                    binding.topImage.translationX = event.x - downX
                    binding.topImage.translationY = event.y - downY
                }
                return true
            }
            MotionEvent.ACTION_POINTER_UP -> {
                if (dragging) {
                    // Freeze: the remaining finger would otherwise jump the image.
                    pinching = false
                    pinchFrozen = true
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (dragging) commitGesture()
                dragging = false
                startPlacement = null
                pinching = false
                pinchFrozen = false
                return true
            }
        }
        return false
    }

    private fun startGesture(event: MotionEvent) {
        if (merging || mode != MODE_OVERLAY) return
        dragging = true
        startPlacement = placement
        downX = event.x
        downY = event.y
        pinchSpan = 0f
        pinching = false
        pinchFrozen = false
        binding.topImage.translationX = 0f
        binding.topImage.translationY = 0f
        binding.topImage.scaleX = 1f
        binding.topImage.scaleY = 1f
    }

    private fun commitGesture() {
        val base = startPlacement ?: return
        val viewWidth = binding.baseImage.width
        val viewHeight = binding.baseImage.height
        if (viewWidth <= 0 || viewHeight <= 0) return
        placement = MergeMath.transformed(
            base,
            binding.topImage.translationX,
            binding.topImage.translationY,
            binding.topImage.scaleX,
            baseWidth,
            baseHeight,
            topWidth,
            topHeight,
            viewWidth,
            viewHeight
        )
        positionTop()
    }

    private fun span(event: MotionEvent): Float {
        if (event.pointerCount < 2) return 0f
        return hypot(event.getX(0) - event.getX(1), event.getY(0) - event.getY(1))
    }

    private fun confirmMerge() {
        if (merging || basePage == null || topPage == null) return
        confirmDialog?.dismiss()
        val message = if (mode == MODE_STACK) {
            R.string.merge_confirm_message_stack
        } else {
            R.string.merge_confirm_message
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.merge_confirm_title)
            .setMessage(message)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.merge_apply) { _, _ -> performMerge() }
            .create()
        confirmDialog = dialog
        dialog.show()
    }

    private fun performMerge() {
        if (merging) return
        val base = basePage ?: return
        val top = topPage ?: return
        merging = true
        binding.btnApplyMerge.isEnabled = false
        binding.btnCancelMerge.isEnabled = false
        binding.modeGroup.isEnabled = false
        val stacked = mode == MODE_STACK
        val chosen = placement

        val progress = AlertDialog.Builder(this)
            .setMessage(R.string.merge_running)
            .setCancelable(false)
            .create()
        mergeDialog = progress
        progress.show()

        lifecycleScope.launch {
            try {
                // Flatten at the same print budget the PDF export uses, so the merged page never
                // needs upscaling later. NonCancellable keeps the file and rows consistent even
                // if the screen rotates or closes mid-merge.
                withContext(NonCancellable + Dispatchers.IO) {
                    val baseBitmap = PageRenderer.render(
                        this@MergeActivity,
                        base,
                        PdfExporter.RENDER_MAX_DIM,
                        includeSignature = false,
                        upscale = true
                    ) ?: throw IllegalStateException("base page could not be rendered")
                    try {
                        val topBitmap = PageRenderer.render(
                            this@MergeActivity,
                            top,
                            PdfExporter.RENDER_MAX_DIM,
                            includeSignature = false,
                            upscale = true
                        ) ?: throw IllegalStateException("top page could not be rendered")
                        try {
                            // Stacked keeps the current page on top and the chosen one below it;
                            // overlay draws the chosen page over the current one.
                            val merged = if (stacked) {
                                MergeComposer.composeStacked(baseBitmap, topBitmap)
                            } else {
                                MergeComposer.compose(baseBitmap, topBitmap, chosen)
                            } ?: throw IllegalStateException("merge could not be allocated")
                            try {
                                val file = app.paths.newPageFile(base.documentId)
                                try {
                                    file.parentFile?.mkdirs()
                                    file.outputStream().use { stream ->
                                        check(
                                            merged.compress(Bitmap.CompressFormat.JPEG, 95, stream)
                                        ) { "could not encode merged page" }
                                    }
                                    app.repository.mergePages(base, top, file)
                                } catch (t: Throwable) {
                                    file.delete()
                                    throw t
                                }
                            } finally {
                                merged.recycle()
                            }
                        } finally {
                            topBitmap.recycle()
                        }
                    } finally {
                        baseBitmap.recycle()
                    }
                }
                progress.dismiss()
                setResult(RESULT_OK, Intent().putExtra(EXTRA_BASE_PAGE_ID, base.id))
                finish()
            } catch (cancelled: CancellationException) {
                // Lifecycle is going down; onDestroy already dismissed the dialogs.
                throw cancelled
            } catch (error: Throwable) {
                progress.dismiss()
                Toast.makeText(this@MergeActivity, R.string.merge_failed, Toast.LENGTH_LONG).show()
                merging = false
            } finally {
                if (mergeDialog === progress) mergeDialog = null
                // A failed merge must leave both buttons usable; a finished screen ignores this.
                binding.btnApplyMerge.isEnabled = true
                binding.btnCancelMerge.isEnabled = true
                binding.modeGroup.isEnabled = true
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putFloat("merge_x", placement.xFrac)
        outState.putFloat("merge_y", placement.yFrac)
        outState.putFloat("merge_w", placement.widthFrac)
        outState.putString("merge_mode", mode)
    }

    override fun onDestroy() {
        previewDialog?.dismiss()
        previewDialog = null
        confirmDialog?.dismiss()
        confirmDialog = null
        mergeDialog?.dismiss()
        mergeDialog = null
        super.onDestroy()
    }
}
