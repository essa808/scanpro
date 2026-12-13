package com.essa.scanpro.ui.review

import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.children
import androidx.lifecycle.lifecycleScope
import androidx.viewpager2.widget.ViewPager2
import com.essa.scanpro.R
import com.essa.scanpro.ScanProApp
import com.essa.scanpro.data.FilterType
import com.essa.scanpro.data.PageCodecs
import com.essa.scanpro.data.db.PageEntity
import com.essa.scanpro.databinding.ActivityReviewBinding
import com.essa.scanpro.databinding.DialogCropBinding
import com.essa.scanpro.imaging.ImageOps
import com.essa.scanpro.imaging.QuadPoint
import com.essa.scanpro.ui.capture.CaptureActivity
import com.google.android.material.chip.Chip
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ReviewActivity : AppCompatActivity() {

    companion object {
        private const val EXTRA_DOC_ID = "doc_id"

        /** Untouched crop: the whole rotated frame, so Apply is a no-op instead of an 8% trim. */
        private val FULL_FRAME_QUAD = listOf(
            QuadPoint(0f, 0f),
            QuadPoint(1f, 0f),
            QuadPoint(1f, 1f),
            QuadPoint(0f, 1f)
        )

        fun newIntent(context: Context, documentId: String): Intent =
            Intent(context, ReviewActivity::class.java).putExtra(EXTRA_DOC_ID, documentId)
    }

    private lateinit var binding: ActivityReviewBinding
    private lateinit var adapter: ReviewPagerAdapter
    private val app by lazy { application as ScanProApp }
    private lateinit var documentId: String
    private var pages: List<PageEntity> = emptyList()

    // Lifecycle-bound so a rotation cannot leak the windows.
    private var cropDialog: Dialog? = null
    private var deleteDialog: AlertDialog? = null

    private val addPageLauncher = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
    ) { reloadPages() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityReviewBinding.inflate(layoutInflater)
        setContentView(binding.root)

        documentId = intent.getStringExtra(EXTRA_DOC_ID) ?: run {
            finish()
            return
        }

        adapter = ReviewPagerAdapter()
        binding.pager.adapter = adapter
        binding.pager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                // A page can carry a different filter: re-tick the chips to match.
                syncFilterChips(position)
            }
        })

        binding.btnCrop.setOnClickListener { currentPage()?.let(::showCropDialog) }
        binding.btnRotate.setOnClickListener { rotateCurrentPage() }
        binding.btnDeletePage.setOnClickListener { deleteCurrentPage() }
        binding.btnAddPage.setOnClickListener {
            val intent = Intent(this, CaptureActivity::class.java)
                .putExtra(CaptureActivity.EXTRA_TARGET_DOC_ID, documentId)
            addPageLauncher.launch(intent)
        }

        // Chips must exist before the first load, since every reload syncs them to the page.
        setupFilterChips()
        reloadPages()
        refreshTitle()
    }

    private fun currentPage(): PageEntity? = adapter.itemAt(binding.pager.currentItem)

    private suspend fun reloadPagesNow() {
        pages = app.repository.pages(documentId)
        if (pages.isEmpty()) {
            finish()
            return
        }
        adapter.submit(pages)
        syncFilterChips()
    }

    private fun reloadPages() {
        lifecycleScope.launch {
            reloadPagesNow()
            refreshTitle()
        }
    }

    private fun setupFilterChips() {
        // Chips need distinct ids: ChipGroup keys its single-selection bookkeeping by view id.
        FilterType.values().forEach { type ->
            val chip = Chip(this).apply {
                id = View.generateViewId()
                text = context.getString(filterLabel(type))
                tag = type
                isCheckable = true
                isClickable = true
                // Material's chip style hides the tick by default, which left selection invisible.
                isCheckedIconVisible = true
            }
            binding.chipGroupFilters.addView(chip)
        }
        binding.chipGroupFilters.setOnCheckedStateChangeListener { group, checkedIds ->
            // The group clears itself while syncing, which arrives here with no checked id.
            val chipId = checkedIds.firstOrNull() ?: return@setOnCheckedStateChangeListener
            val chip = group.findViewById<Chip>(chipId) ?: return@setOnCheckedStateChangeListener
            val type = chip.tag as? FilterType ?: return@setOnCheckedStateChangeListener
            val page = currentPage() ?: return@setOnCheckedStateChangeListener
            // Also the recursion guard: syncing re-checks the current page's own filter.
            if (page.filter != type.name) {
                lifecycleScope.launch {
                    // Re-read the row so a crop/rotation written since this snapshot survives.
                    val fresh = app.repository.page(page.id) ?: return@launch
                    app.repository.updatePage(fresh.copy(filter = type.name))
                    reloadPages()
                }
            }
        }
    }

    /**
     * Ticks the chip matching [position]'s stored filter. Passing the position matters because
     * the pager's current item is already updated when [ViewPager2.OnPageChangeCallback.onPageSelected] runs,
     * while the adapter may still be showing the previous page.
     */
    private fun syncFilterChips(position: Int = binding.pager.currentItem) {
        val filter = pages.getOrNull(position)?.filter ?: adapter.itemAt(position)?.filter
        val chip = binding.chipGroupFilters.children
            .mapNotNull { it as? Chip }
            .firstOrNull { (it.tag as? FilterType)?.name == filter }
        if (chip != null) {
            binding.chipGroupFilters.check(chip.id)
        } else {
            // selectionRequired rejects clearCheck(), so lift it for the duration of the clear.
            binding.chipGroupFilters.isSelectionRequired = false
            binding.chipGroupFilters.clearCheck()
            binding.chipGroupFilters.isSelectionRequired = true
        }
    }

    private fun filterLabel(type: FilterType): Int = when (type) {
        FilterType.ORIGINAL -> R.string.filter_original
        FilterType.AUTO -> R.string.filter_auto
        FilterType.BW -> R.string.filter_bw
        FilterType.GRAY -> R.string.filter_gray
        FilterType.LIGHTEN -> R.string.filter_lighten
    }

    private fun refreshTitle() {
        lifecycleScope.launch {
            binding.toolbar.title = app.repository.document(documentId)?.title
                ?: getString(R.string.app_name)
        }
    }

    override fun onDestroy() {
        cropDialog?.dismiss()
        cropDialog = null
        deleteDialog?.dismiss()
        deleteDialog = null
        super.onDestroy()
    }

    private fun showCropDialog(page: PageEntity) {
        lifecycleScope.launch {
            // Fractions in the dialog are measured on the rotated bitmap, matching PageRenderer.
            val preview = withContext(Dispatchers.IO) {
                val base = ImageOps.decodeSampled(page.originalPath, 1600) ?: return@withContext null
                ImageOps.rotate(base, page.rotation)
            } ?: return@launch

            cropDialog?.dismiss()
            val dialog = Dialog(this@ReviewActivity, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
            val dialogBinding = DialogCropBinding.inflate(LayoutInflater.from(this@ReviewActivity))
            dialog.setContentView(dialogBinding.root)
            dialog.window?.setBackgroundDrawable(ColorDrawable(Color.BLACK))
            dialog.window?.setLayout(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            dialogBinding.cropView.setBitmap(preview)
            // Seed the stored crop (or the full frame) so re-cropping never trims by default.
            dialogBinding.cropView.setInitialQuad(
                PageCodecs.decodeCrop(page.crop) ?: FULL_FRAME_QUAD
            )
            dialogBinding.btnCancelCrop.setOnClickListener { dialog.dismiss() }
            dialogBinding.btnApplyCrop.setOnClickListener {
                val fractions = dialogBinding.cropView.fractions()
                lifecycleScope.launch {
                    app.repository.updatePage(page.copy(crop = PageCodecs.encodeCrop(fractions)))
                    dialog.dismiss()
                    reloadPages()
                }
            }
            cropDialog = dialog
            dialog.show()
        }
    }

    private fun rotateCurrentPage() {
        val page = currentPage() ?: return
        // Crop fractions refer to the rotated dimensions, so they cannot survive a new angle.
        val rotated = page.copy(
            rotation = (page.rotation + 90) % 360,
            crop = null
        )
        lifecycleScope.launch {
            app.repository.updatePage(rotated)
            reloadPages()
        }
    }

    private fun deleteCurrentPage() {
        val page = currentPage() ?: return
        deleteDialog?.dismiss()
        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.delete_page)
            .setMessage(R.string.delete_page_message)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.delete) { _, _ ->
                lifecycleScope.launch {
                    app.repository.deletePage(page)
                    reloadPages()
                }
            }
            .create()
        deleteDialog = dialog
        dialog.show()
    }
}
