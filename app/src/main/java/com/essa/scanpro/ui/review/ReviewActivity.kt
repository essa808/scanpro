package com.essa.scanpro.ui.review

import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.children
import androidx.lifecycle.lifecycleScope
import androidx.viewpager2.widget.ViewPager2
import com.essa.scanpro.R
import com.essa.scanpro.ScanProApp
import com.essa.scanpro.data.DocumentRepository
import com.essa.scanpro.data.FilterType
import com.essa.scanpro.data.PageCodecs
import com.essa.scanpro.data.SignatureOverlayData
import com.essa.scanpro.data.db.PageEntity
import com.essa.scanpro.databinding.ActivityReviewBinding
import com.essa.scanpro.databinding.DialogCropBinding
import com.essa.scanpro.databinding.DialogExportBinding
import com.essa.scanpro.databinding.DialogExportProgressBinding
import com.essa.scanpro.export.ImageExporter
import com.essa.scanpro.imaging.DocumentDetector
import com.essa.scanpro.imaging.ImageOps
import com.essa.scanpro.imaging.QuadPoint
import com.essa.scanpro.ocr.OcrEngine
import com.essa.scanpro.pdf.PdfExporter
import com.essa.scanpro.signature.OverlayMath
import com.essa.scanpro.ui.capture.CaptureActivity
import com.essa.scanpro.ui.merge.MergeActivity
import com.essa.scanpro.ui.ocr.OcrResultActivity
import com.essa.scanpro.ui.signature.SignatureActivity
import com.essa.scanpro.util.ImportUtils
import com.essa.scanpro.util.ShareUtils
import com.google.android.material.chip.Chip
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max
import kotlin.math.min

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
    private var exportOptionsDialog: AlertDialog? = null
    private var exportDialog: AlertDialog? = null
    private var ocrDialog: AlertDialog? = null
    private var signaturePickerDialog: AlertDialog? = null
    private var shareDialog: AlertDialog? = null
    private var mergePickerDialog: AlertDialog? = null
    private var addPageDialog: AlertDialog? = null

    /** Guards against a second import while the first is still copying and inserting pages. */
    private var importingPages = false

    /** Page to show once a reload lands, e.g. the page that just absorbed a merge. */
    private var pendingSelectPageId: String? = null

    /** Re-entrancy guard: one export at a time, enforced through btnExport as well. */
    private var exporting = false

    /** A share exports a fresh PDF, so it shares the export guard's exclusivity. */
    private var sharing = false

    /** Same idea for OCR, which is slower still on its first (asset-copy) run. */
    private var ocrRunning = false

    /**
     * A freshly drawn signature can come back before the adapter has any page (recreation), so it
     * is parked here and applied once the first reload has populated the pager.
     */
    private var pendingSignature: String? = null

    /** Which page a freshly drawn signature is meant for, so a recreation cannot retarget it. */
    private var signatureTargetPageId: String? = null

    /** Ink colour returned with a freshly drawn signature; 0 means "as stored in the PNG". */
    private var pendingSignatureColor = 0

    /**
     * Newest placement that is not yet reflected in the adapter. Rapid taps build on it so each
     * one counts even while the previous write is still in flight.
     */
    private var pendingSignatureEdit: SignatureOverlayData? = null
    private var pendingSignatureEditPageId: String? = null

    /** The placement controls are shown only while the user is editing a signature. */
    private var signatureEditing = false

    private val addPageLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { reloadPages() }

    private val pageImportLauncher = registerForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris -> importPages(uris) }

    private val mergeLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            pendingSelectPageId = result.data?.getStringExtra(MergeActivity.EXTRA_BASE_PAGE_ID)
            reloadPages()
        }
    }

    private val signatureLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val name = result.data?.getStringExtra(SignatureActivity.EXTRA_SIGNATURE_FILE)
        val color = result.data?.getIntExtra(SignatureActivity.EXTRA_SIGNATURE_COLOR, 0) ?: 0
        if (result.resultCode == RESULT_OK && name != null) {
            // Right after a recreation the adapter may still be empty: keep these for later.
            val page = currentPage()
            if (page == null) {
                pendingSignature = name
                pendingSignatureColor = color
            } else {
                applySignature(name, page, color)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityReviewBinding.inflate(layoutInflater)
        setContentView(binding.root)

        documentId = intent.getStringExtra(EXTRA_DOC_ID) ?: run {
            finish()
            return
        }

        // A signature drawn across a recreation must still reach the page it was meant for.
        pendingSignature = savedInstanceState?.getString("pendingSignature")
        signatureTargetPageId = savedInstanceState?.getString("signatureTargetPageId")
        pendingSignatureColor = savedInstanceState?.getInt("pendingSignatureColor", 0) ?: 0

        adapter = ReviewPagerAdapter()
        binding.pager.adapter = adapter
        adapter.onSignaturePlaced = { pageId, placement ->
            // Only the page on screen can be edited by a finger; a stale callback is ignored.
            if (currentPage()?.id == pageId) {
                updateSignature {
                    it.copy(
                        xFrac = placement.xFrac,
                        yFrac = placement.yFrac,
                        widthFrac = placement.widthFrac
                    )
                }
            }
        }
        adapter.onSignatureTapped = {
            signatureEditing = true
            updateSignatureControls()
        }
        binding.pager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                // A page can carry a different filter: re-tick the chips to match.
                syncFilterChips(position)
            }
        })
        binding.pager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                // Controls belong to the page being edited; a page turn collapses them.
                signatureEditing = false
                updateSignatureControls()
            }
        })

        binding.btnCrop.setOnClickListener { currentPage()?.let(::showCropDialog) }
        binding.btnRotate.setOnClickListener { rotateCurrentPage() }
        binding.btnDeletePage.setOnClickListener { deleteCurrentPage() }
        binding.btnAddPage.setOnClickListener { showAddPageChooser() }
        binding.btnMerge.setOnClickListener { showMergePicker() }
        binding.btnExport.setOnClickListener { showExportDialog() }
        binding.btnOcr.setOnClickListener { runOcr() }
        binding.btnSignature.setOnClickListener { showSignaturePicker() }
        binding.btnShare.setOnClickListener { showShareChooser() }
        binding.btnSignUp.setOnClickListener { nudgeSignature(0f, -0.03f) }
        binding.btnSignDown.setOnClickListener { nudgeSignature(0f, 0.03f) }
        binding.btnSignLeftMove.setOnClickListener { nudgeSignature(-0.03f, 0f) }
        binding.btnSignRightMove.setOnClickListener { nudgeSignature(0.03f, 0f) }
        binding.btnSignSmaller.setOnClickListener { scaleSignature(-0.05f) }
        binding.btnSignBigger.setOnClickListener { scaleSignature(0.05f) }
        binding.btnSignRotateLeft.setOnClickListener { rotateSignature(-15f) }
        binding.btnSignRotateRight.setOnClickListener { rotateSignature(15f) }
        binding.btnSignColorBlack.setOnClickListener { setSignatureColor(android.graphics.Color.BLACK) }
        binding.btnSignColorBlue.setOnClickListener {
            setSignatureColor(android.graphics.Color.parseColor("#1565C0"))
        }
        binding.btnSignColorRed.setOnClickListener {
            setSignatureColor(android.graphics.Color.parseColor("#C62828"))
        }
        binding.btnSignColorGreen.setOnClickListener {
            setSignatureColor(android.graphics.Color.parseColor("#2E7D32"))
        }
        binding.btnSignRemove.setOnClickListener {
            val page = currentPage() ?: return@setOnClickListener
            pendingSignatureEdit = null
            pendingSignatureEditPageId = null
            signatureEditing = false
            lifecycleScope.launch {
                // Re-read the row so a crop/rotation written since this snapshot survives.
                val fresh = runCatching { app.repository.page(page.id) }.getOrNull() ?: page
                app.repository.updatePage(fresh.copy(signature = null))
                reloadPages()
            }
        }
        binding.btnSignSave.setOnClickListener {
            signatureEditing = false
            updateSignatureControls()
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
        pendingSelectPageId?.let { id ->
            pendingSelectPageId = null
            val index = pages.indexOfFirst { it.id == id }
            if (index >= 0) binding.pager.setCurrentItem(index, false)
        }
        syncFilterChips()
        updateSignatureControls()
        pendingSignature?.let { name ->
            pendingSignature = null
            val color = pendingSignatureColor
            pendingSignatureColor = 0
            // Prefer the page the signature was drawn for over whatever is showing now.
            val target = signatureTargetPageId?.let { id -> pages.firstOrNull { it.id == id } }
                ?: currentPage()
            signatureTargetPageId = null
            if (target != null) applySignature(name, target, color)
        }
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

    /** Ticks the chip matching the stored filter of the page at [position]. */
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

    /**
     * Shows the placement row only while a signature is being edited on the current page. The
     * row collapses on «حفظ» and comes back when the signature itself is tapped.
     */
    private fun updateSignatureControls() {
        val editing = signatureEditing && currentPage()?.signature != null
        binding.signActions.visibility = if (editing) View.VISIBLE else View.GONE
    }

    private fun showSignaturePicker() {
        // Newest first, since a freshly drawn signature is the one most likely wanted.
        val files = app.paths.signaturesDir.listFiles()
            ?.sortedByDescending { it.lastModified() }
            .orEmpty()
        val labels = files.map { it.name }.toMutableList()
        labels.add(0, getString(R.string.signature_new))
        signaturePickerDialog?.dismiss()
        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.signature_choose)
            .setItems(labels.toTypedArray()) { _, which ->
                if (which == 0) {
                    // Remember the target: the drawing activity may outlive this instance.
                    signatureTargetPageId = currentPage()?.id
                    signatureLauncher.launch(SignatureActivity.newIntent(this))
                } else {
                    val page = currentPage()
                    if (page != null) applySignature(files[which - 1].name, page)
                }
            }
            .create()
        signaturePickerDialog = dialog
        dialog.show()
    }

    private fun applySignature(fileName: String, page: PageEntity?, color: Int = 0) {
        if (page == null) return
        // A new signature replaces the old one, so any unsaved placement belongs to the old one.
        pendingSignatureEdit = null
        pendingSignatureEditPageId = null
        // Default placement: horizontally centred, low on the page, where a signature belongs.
        val overlay = SignatureOverlayData(0.5f, 0.6f, 0.4f, 0f, fileName, color)
        // A new signature opens straight into editing, so its placement row is shown.
        signatureEditing = true
        lifecycleScope.launch {
            // Re-read the row so a crop/rotation written since this snapshot survives.
            val fresh = runCatching { app.repository.page(page.id) }.getOrNull() ?: page
            app.repository.updatePage(fresh.copy(signature = PageCodecs.encodeSignature(overlay)))
            reloadPages()
        }
    }

    private fun updateSignature(
        transform: (SignatureOverlayData) -> SignatureOverlayData
    ) {
        val page = currentPage() ?: return
        // The stored row goes stale between a tap and the adapter reload, so follow the local
        // pending value while it belongs to this page.
        val overlay = pendingSignatureEdit.takeIf { pendingSignatureEditPageId == page.id }
            ?: PageCodecs.decodeSignature(page.signature)
        if (overlay == null) {
            Toast.makeText(this, R.string.signature_add_first, Toast.LENGTH_SHORT).show()
            return
        }
        val updated = transform(overlay)
        pendingSignatureEdit = updated
        pendingSignatureEditPageId = page.id
        lifecycleScope.launch {
            // Re-read the row so a crop/rotation written since this snapshot survives.
            val fresh = runCatching { app.repository.page(page.id) }.getOrNull() ?: page
            app.repository.updatePage(fresh.copy(signature = PageCodecs.encodeSignature(updated)))
            reloadPagesNow()
            // A newer tap may have arrived during the write; only clear when nothing is pending.
            if (pendingSignatureEdit == updated) {
                pendingSignatureEdit = null
                pendingSignatureEditPageId = null
            }
        }
    }

    private fun nudgeSignature(dx: Float, dy: Float) {
        updateSignature { current ->
            val (cx, cy) = OverlayMath.clampFractions(current.xFrac + dx, current.yFrac + dy)
            // Keep the whole box on the page: the centre cannot come closer to an edge than half
            // the overlay width. min/max also keeps the range valid for a corrupt widthFrac > 1.
            val half = current.widthFrac / 2f
            current.copy(
                xFrac = cx.coerceIn(min(half, 1f - half), max(half, 1f - half)),
                yFrac = cy
            )
        }
    }

    private fun scaleSignature(delta: Float) {
        updateSignature { current ->
            current.copy(widthFrac = (current.widthFrac + delta).coerceIn(0.1f, 0.9f))
        }
    }

    private fun rotateSignature(delta: Float) {
        updateSignature { current -> current.copy(rotation = current.rotation + delta) }
    }

    /** Re-tints the overlay ink; black maps to 0, which means "keep the PNG as drawn". */
    private fun setSignatureColor(color: Int) {
        val stored = if (color == android.graphics.Color.BLACK) 0 else color
        updateSignature { current -> current.copy(color = stored) }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        // Both halves travel together: a target without a name would apply nothing.
        outState.putString("pendingSignature", pendingSignature)
        outState.putString("signatureTargetPageId", signatureTargetPageId)
    }

    override fun onDestroy() {
        cropDialog?.dismiss()
        cropDialog = null
        deleteDialog?.dismiss()
        deleteDialog = null
        exportOptionsDialog?.dismiss()
        exportOptionsDialog = null
        exportDialog?.dismiss()
        exportDialog = null
        ocrDialog?.dismiss()
        ocrDialog = null
        signaturePickerDialog?.dismiss()
        signaturePickerDialog = null
        shareDialog?.dismiss()
        shareDialog = null
        mergePickerDialog?.dismiss()
        mergePickerDialog = null
        addPageDialog?.dismiss()
        addPageDialog = null
        super.onDestroy()
    }

    /** Lets the user add a page either by camera capture or by importing local images. */
    private fun showAddPageChooser() {
        addPageDialog?.dismiss()
        val options = arrayOf(
            getString(R.string.add_page_camera),
            getString(R.string.add_page_import)
        )
        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.add_page)
            .setItems(options) { _, which ->
                when (which) {
                    0 -> {
                        val intent = Intent(this, CaptureActivity::class.java)
                            .putExtra(CaptureActivity.EXTRA_TARGET_DOC_ID, documentId)
                        addPageLauncher.launch(intent)
                    }
                    1 -> pageImportLauncher.launch(arrayOf("image/*"))
                }
            }
            .create()
        addPageDialog = dialog
        dialog.show()
    }

    /** Copies picked images to tmp, appends them as pages, and cleans up whatever was not used. */
    private fun importPages(uris: List<Uri>) {
        if (uris.isEmpty() || importingPages) return
        importingPages = true
        lifecycleScope.launch {
            try {
                val files = withContext(Dispatchers.IO) {
                    uris.mapNotNull { uri ->
                        ImportUtils.copyUriToTmp(contentResolver, app.paths, uri)
                    }
                }
                if (files.isEmpty()) {
                    Toast.makeText(this@ReviewActivity, R.string.import_failed, Toast.LENGTH_LONG)
                        .show()
                    return@launch
                }
                var added = 0
                var firstId: String? = null
                var hitLimit = false
                var failed = false
                for (file in files) {
                    if (pages.size + added >= DocumentRepository.MAX_PAGES) {
                        hitLimit = true
                        break
                    }
                    try {
                        val page = withContext(Dispatchers.IO) {
                            app.repository.addPage(documentId, file)
                        }
                        if (firstId == null) firstId = page.id
                        added++
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Throwable) {
                        failed = true
                        break
                    }
                }
                // addPage deletes the tmp source it consumes; anything left was skipped.
                withContext(NonCancellable + Dispatchers.IO) {
                    files.forEach { if (it.exists()) it.delete() }
                }
                if (hitLimit) {
                    Toast.makeText(
                        this@ReviewActivity,
                        R.string.duplicate_page_limit,
                        Toast.LENGTH_LONG
                    ).show()
                } else if (failed) {
                    Toast.makeText(this@ReviewActivity, R.string.import_failed, Toast.LENGTH_LONG)
                        .show()
                }
                if (added > 0) {
                    pendingSelectPageId = firstId
                    reloadPages()
                }
            } finally {
                importingPages = false
            }
        }
    }

    /** Starts the overlay editor: the current page is the base, another page goes on top. */
    private fun showMergePicker() {
        val current = currentPage() ?: return
        val others = pages.filter { it.id != current.id }
        if (others.isEmpty()) {
            Toast.makeText(this, R.string.merge_needs_two_pages, Toast.LENGTH_SHORT).show()
            return
        }
        if (others.size == 1) {
            launchMerge(current, others.first())
            return
        }
        val labels = others.map {
            getString(R.string.merge_page_item, pages.indexOf(it) + 1)
        }.toTypedArray()
        mergePickerDialog?.dismiss()
        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.merge_choose_page)
            .setItems(labels) { _, which -> launchMerge(current, others[which]) }
            .create()
        mergePickerDialog = dialog
        dialog.show()
    }

    private fun launchMerge(base: PageEntity, top: PageEntity) {
        mergeLauncher.launch(MergeActivity.newIntent(this, documentId, base.id, top.id))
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
            // A match-parent dialog draws edge to edge, so the Apply row would sit under the
            // navigation bar and be unreachable; keep the content inside the system bars.
            ViewCompat.setOnApplyWindowInsetsListener(dialogBinding.root) { view, insets ->
                val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                insets
            }
            dialogBinding.cropView.setBitmap(preview)
            val stored = PageCodecs.decodeCrop(page.crop)
            if (stored != null) {
                dialogBinding.cropView.setInitialQuad(stored)
            } else {
                // No stored crop yet: suggest the detected page border, else the full frame.
                dialogBinding.cropView.setInitialQuad(FULL_FRAME_QUAD)
                val detected = withContext(Dispatchers.IO) { DocumentDetector.detect(preview) }
                if (detected != null) dialogBinding.cropView.setInitialQuad(detected)
            }
            dialogBinding.btnResetCrop.setOnClickListener {
                dialogBinding.cropView.setInitialQuad(FULL_FRAME_QUAD)
            }
            dialogBinding.btnDetectCrop.setOnClickListener {
                dialogBinding.btnDetectCrop.isEnabled = false
                lifecycleScope.launch {
                    val detected = withContext(Dispatchers.IO) { DocumentDetector.detect(preview) }
                    if (detected != null) {
                        dialogBinding.cropView.setInitialQuad(detected)
                    } else {
                        Toast.makeText(
                            this@ReviewActivity,
                            R.string.detect_failed,
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                    dialogBinding.btnDetectCrop.isEnabled = true
                }
            }
            dialogBinding.btnCancelCrop.setOnClickListener { dialog.dismiss() }
            dialogBinding.btnApplyCrop.setOnClickListener {
                val fractions = dialogBinding.cropView.fractions()
                lifecycleScope.launch {
                    // Re-read the row so a rotation or filter written since the dialog opened
                    // survives instead of being overwritten by this pre-decode snapshot.
                    val fresh = runCatching { app.repository.page(page.id) }.getOrNull() ?: page
                    app.repository.updatePage(fresh.copy(crop = PageCodecs.encodeCrop(fractions)))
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
        // Rotation rewrites the overlay frame, so an earlier unsaved placement no longer applies.
        pendingSignatureEdit = null
        pendingSignatureEditPageId = null
        signatureEditing = false
        lifecycleScope.launch {
            // Re-read so a filter, crop or signature written meanwhile is not clobbered.
            val fresh = runCatching { app.repository.page(page.id) }.getOrNull() ?: page
            // A carried signature has to turn with the content or it lands in the wrong place.
            val rotatedOverlay = PageCodecs.decodeSignature(fresh.signature)?.let(OverlayMath::rotated)
            // Crop fractions refer to the rotated dimensions, so they cannot survive a new angle.
            val rotated = fresh.copy(
                rotation = (fresh.rotation + 90) % 360,
                crop = null,
                // Keep an unreadable stored payload untouched instead of dropping it.
                signature = if (fresh.signature == null) null
                else rotatedOverlay?.let(PageCodecs::encodeSignature) ?: fresh.signature
            )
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

    private fun showExportDialog() {
        if (exporting || sharing) return
        lifecycleScope.launch {
            // Resolve the name first so the field never shows a stale or flickering value.
            val defaultName = app.repository.document(documentId)?.title
                ?.takeIf { it.isNotBlank() }
                ?: getString(R.string.untitled)
            val dialogBinding = DialogExportBinding.inflate(layoutInflater)
            dialogBinding.editName.setText(defaultName)
            // Preselect the user's saved default quality; export still uses the radio below.
            when (getSharedPreferences("settings", MODE_PRIVATE).getInt("quality", 85)) {
                70 -> dialogBinding.radioLow.isChecked = true
                95 -> dialogBinding.radioHigh.isChecked = true
                else -> dialogBinding.radioMedium.isChecked = true
            }
            // Page size and password only apply to a PDF, so images hide those rows.
            dialogBinding.radioFormat.setOnCheckedChangeListener { _, checkedId ->
                val visibility =
                    if (checkedId == R.id.radioFormatImages) View.GONE else View.VISIBLE
                dialogBinding.labelSize.visibility = visibility
                dialogBinding.radioSize.visibility = visibility
                dialogBinding.editPassword.visibility = visibility
            }

            exportOptionsDialog?.dismiss()
            val dialog = AlertDialog.Builder(this@ReviewActivity)
                .setTitle(R.string.export_title)
                .setView(dialogBinding.root)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.export_action) { _, _ ->
                    val name = dialogBinding.editName.text.toString().trim()
                        .ifEmpty { getString(R.string.untitled) }
                    val quality = when (dialogBinding.radioQuality.checkedRadioButtonId) {
                        R.id.radioLow -> 70
                        R.id.radioHigh -> 95
                        else -> 85
                    }
                    if (dialogBinding.radioFormat.checkedRadioButtonId == R.id.radioFormatImages) {
                        exportImages(name, quality)
                    } else {
                        val a4 = dialogBinding.radioSize.checkedRadioButtonId == R.id.radioA4
                        val password = dialogBinding.editPassword.text.toString().ifBlank { null }
                        exportPdf(name, a4, quality, password)
                    }
                }
                .create()
            exportOptionsDialog = dialog
            dialog.show()
        }
    }

    /** Letters and digits of any script survive; path-hostile characters collapse. */
    private fun safeFileName(name: String): String =
        name.replace(Regex("[^\\p{L}\\p{N} _-]"), "_")
            .take(60)
            .trim()
            .ifEmpty { getString(R.string.untitled) }

    private fun defaultQuality(): Int =
        getSharedPreferences("settings", MODE_PRIVATE).getInt("quality", 85)

    /**
     * Exports every page as its own JPEG into the exports folder, then opens the share chooser
     * with all of them so the user can send or save them right away.
     */
    private fun exportImages(name: String, quality: Int) {
        if (exporting || sharing) return
        exporting = true
        binding.btnExport.isEnabled = false

        // Non-cancellable progress: dismissing it mid-write would only hide the failure.
        val progress = AlertDialog.Builder(this)
            .setView(DialogExportProgressBinding.inflate(layoutInflater).root)
            .setCancelable(false)
            .create()
        exportDialog = progress
        progress.show()

        lifecycleScope.launch {
            try {
                val safeName = safeFileName(name)
                val files = ImageExporter.export(
                    this@ReviewActivity,
                    app.repository.pages(documentId),
                    app.paths.exportsDir,
                    safeName,
                    quality
                )
                progress.dismiss()
                Toast.makeText(
                    this@ReviewActivity,
                    getString(R.string.export_images_done, files.size),
                    Toast.LENGTH_SHORT
                ).show()
                val shared = runCatching {
                    ShareUtils.shareFiles(this@ReviewActivity, files, "image/jpeg")
                }.isSuccess
                if (!shared) {
                    Toast.makeText(this@ReviewActivity, R.string.share_failed, Toast.LENGTH_LONG)
                        .show()
                }
            } catch (cancelled: CancellationException) {
                // Rotation or exit cancelled the export; ImageExporter already deleted the
                // files written so far, and onDestroy dismissed the progress dialog.
                throw cancelled
            } catch (error: Throwable) {
                progress.dismiss()
                Toast.makeText(this@ReviewActivity, R.string.export_failed, Toast.LENGTH_LONG)
                    .show()
            } finally {
                if (exportDialog === progress) exportDialog = null
                exporting = false
                binding.btnExport.isEnabled = true
            }
        }
    }

    private fun exportPdf(name: String, a4: Boolean, quality: Int, password: String?) {
        if (exporting || sharing) return
        exporting = true
        binding.btnExport.isEnabled = false

        // Non-cancellable progress: dismissing it mid-write would only hide the failure.
        val progress = AlertDialog.Builder(this)
            .setView(DialogExportProgressBinding.inflate(layoutInflater).root)
            .setCancelable(false)
            .create()
        exportDialog = progress
        progress.show()

        lifecycleScope.launch {
            try {
                // Letters and digits of any script survive; path-hostile characters collapse.
                // The cap keeps multi-byte titles inside the filesystem's name limit.
                val safeName = safeFileName(name)
                val output = withContext(Dispatchers.IO) {
                    PdfExporter.uniqueOutput(app.paths.exportsDir, safeName)
                }
                PdfExporter.export(
                    this@ReviewActivity,
                    app.repository.pages(documentId),
                    output,
                    a4,
                    quality,
                    password
                )
                progress.dismiss()
                Toast.makeText(this@ReviewActivity, R.string.export_done, Toast.LENGTH_SHORT).show()
                openPdf(output)
            } catch (cancelled: CancellationException) {
                // Rotation or exit cancelled the export; PdfExporter already deleted the partial
                // file, and onDestroy dismissed the progress dialog.
                throw cancelled
            } catch (rejected: com.essa.scanpro.pdf.PasswordRejectedException) {
                progress.dismiss()
                Toast.makeText(this@ReviewActivity, R.string.password_rejected, Toast.LENGTH_LONG)
                    .show()
            } catch (error: Throwable) {
                progress.dismiss()
                Toast.makeText(this@ReviewActivity, R.string.export_failed, Toast.LENGTH_LONG)
                    .show()
            } finally {
                if (exportDialog === progress) exportDialog = null
                exporting = false
                binding.btnExport.isEnabled = true
            }
        }
    }

    /** Asks whether to share the document as a PDF or as one JPG per page. */
    private fun showShareChooser() {
        if (exporting || sharing) return
        val options = arrayOf(
            getString(R.string.share_pdf),
            getString(R.string.share_images)
        )
        shareDialog?.dismiss()
        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.share_choose)
            .setItems(options) { _, which ->
                if (which == 0) sharePdf() else shareImages()
            }
            .create()
        shareDialog = dialog
        dialog.show()
    }

    /**
     * Shares the document as a PDF exported on the spot, so what the recipient gets always
     * matches the pages on screen. Mirrors [exportPdf]'s progress and cancellation behaviour.
     */
    private fun sharePdf() {
        if (exporting || sharing) return
        sharing = true
        binding.btnShare.isEnabled = false

        // Non-cancellable progress: dismissing it mid-write would only hide the failure.
        val progress = AlertDialog.Builder(this)
            .setView(DialogExportProgressBinding.inflate(layoutInflater).root)
            .setCancelable(false)
            .create()
        shareDialog = progress
        progress.show()

        lifecycleScope.launch {
            try {
                // A fixed base name keeps shared files recognisable; uniqueOutput avoids
                // overwriting an earlier share of the same document.
                val output = withContext(Dispatchers.IO) {
                    PdfExporter.uniqueOutput(app.paths.exportsDir, "share", "pdf")
                }
                PdfExporter.export(
                    this@ReviewActivity,
                    app.repository.pages(documentId),
                    output,
                    a4 = true,
                    quality = defaultQuality(),
                    password = null
                )
                progress.dismiss()
                // A missing chooser target must not crash an otherwise successful export.
                val shared = runCatching {
                    ShareUtils.shareFile(this@ReviewActivity, output, "application/pdf")
                }.isSuccess
                if (!shared) {
                    Toast.makeText(this@ReviewActivity, R.string.share_failed, Toast.LENGTH_LONG)
                        .show()
                }
            } catch (cancelled: CancellationException) {
                // Rotation or exit cancelled the share; PdfExporter already deleted the partial
                // file, and onDestroy dismissed the progress dialog.
                throw cancelled
            } catch (error: Throwable) {
                progress.dismiss()
                Toast.makeText(this@ReviewActivity, R.string.export_failed, Toast.LENGTH_LONG)
                    .show()
            } finally {
                if (shareDialog === progress) shareDialog = null
                sharing = false
                binding.btnShare.isEnabled = true
            }
        }
    }

    /** Shares one JPEG per page, rendered on the spot at print resolution. */
    private fun shareImages() {
        if (exporting || sharing) return
        sharing = true
        binding.btnShare.isEnabled = false

        val progress = AlertDialog.Builder(this)
            .setView(DialogExportProgressBinding.inflate(layoutInflater).root)
            .setCancelable(false)
            .create()
        shareDialog = progress
        progress.show()

        lifecycleScope.launch {
            try {
                val files = ImageExporter.export(
                    this@ReviewActivity,
                    app.repository.pages(documentId),
                    app.paths.exportsDir,
                    "share",
                    defaultQuality()
                )
                progress.dismiss()
                // A missing chooser target must not crash an otherwise successful export.
                val shared = runCatching {
                    ShareUtils.shareFiles(this@ReviewActivity, files, "image/jpeg")
                }.isSuccess
                if (!shared) {
                    Toast.makeText(this@ReviewActivity, R.string.share_failed, Toast.LENGTH_LONG)
                        .show()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                progress.dismiss()
                Toast.makeText(this@ReviewActivity, R.string.export_failed, Toast.LENGTH_LONG)
                    .show()
            } finally {
                if (shareDialog === progress) shareDialog = null
                sharing = false
                binding.btnShare.isEnabled = true
            }
        }
    }

    private fun runOcr() {
        if (ocrRunning) return
        val page = currentPage() ?: return
        ocrRunning = true
        binding.btnOcr.isEnabled = false

        // Not user-cancellable; leaving the screen cancels the job, which now also stops the
        // native engine instead of letting it finish unobserved.
        val progress = AlertDialog.Builder(this)
            .setMessage(R.string.ocr_running)
            .setCancelable(false)
            .create()
        ocrDialog = progress
        progress.show()

        lifecycleScope.launch {
            try {
                val text = OcrEngine.recognize(this@ReviewActivity, page)
                progress.dismiss()
                if (text.isBlank()) {
                    Toast.makeText(this@ReviewActivity, R.string.ocr_empty, Toast.LENGTH_LONG).show()
                } else {
                    // Re-read the row so a crop or rotation written since the click survives;
                    // a failed read falls back to the snapshot instead of losing the text.
                    val fresh = runCatching { app.repository.page(page.id) }.getOrNull() ?: page
                    // A failed write must not throw away a recognition that already succeeded:
                    // the text is still shown, only its persistence is best-effort.
                    runCatching { app.repository.updatePage(fresh.copy(ocrText = text)) }
                        // Cancellation is not a write failure: let the handler below see it.
                        .onFailure { if (it is CancellationException) throw it }
                    // Refresh the adapter snapshot, otherwise a later rotate or crop would write
                    // this stale row back and null the text that was just stored.
                    reloadPages()
                    startActivity(OcrResultActivity.newIntent(this@ReviewActivity, text))
                }
            } catch (cancelled: CancellationException) {
                // Rotation or exit cancelled the run; onDestroy dismissed the progress window.
                throw cancelled
            } catch (error: Throwable) {
                // A failed engine init or unreadable page must not read as "no text found".
                progress.dismiss()
                Toast.makeText(this@ReviewActivity, R.string.ocr_failed, Toast.LENGTH_LONG).show()
            } finally {
                if (ocrDialog === progress) ocrDialog = null
                ocrRunning = false
                binding.btnOcr.isEnabled = true
            }
        }
    }

    private fun openPdf(file: File) {
        // No PDF viewer installed is a normal outcome, not a crash.
        val launched = runCatching {
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
            val intent = Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/pdf")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            startActivity(intent)
        }.isSuccess
        if (!launched) {
            Toast.makeText(this, R.string.no_pdf_viewer, Toast.LENGTH_LONG).show()
        }
    }
}
