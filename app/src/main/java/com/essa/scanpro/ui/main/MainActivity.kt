package com.essa.scanpro.ui.main

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.EditText
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.GridLayoutManager
import com.essa.scanpro.R
import com.essa.scanpro.ScanProApp
import com.essa.scanpro.data.DocumentRepository
import com.essa.scanpro.data.db.DocumentEntity
import com.essa.scanpro.databinding.ActivityMainBinding
import com.essa.scanpro.ui.capture.CaptureActivity
import com.essa.scanpro.ui.review.ReviewActivity
import com.essa.scanpro.ui.settings.SettingsActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var adapter: DocumentAdapter
    private val app by lazy { application as ScanProApp }
    private var allDocuments: List<DocumentEntity> = emptyList()
    private var query: String = ""
    private var menuDialog: AlertDialog? = null
    private var renameDialog: AlertDialog? = null
    private var deleteDialog: AlertDialog? = null

    private val importLauncher = registerForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris -> importImages(uris) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        adapter = DocumentAdapter(
            onClick = { startActivity(ReviewActivity.newIntent(this, it.id)) },
            onLongClick = { showDocumentMenu(it) }
        )
        binding.recycler.layoutManager = GridLayoutManager(this, 2)
        binding.recycler.adapter = adapter

        binding.fabScan.setOnClickListener {
            startActivity(Intent(this, CaptureActivity::class.java))
        }
        binding.toolbar.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.action_import -> {
                    importLauncher.launch(arrayOf("image/*"))
                    true
                }
                R.id.action_settings -> {
                    startActivity(Intent(this, SettingsActivity::class.java))
                    true
                }
                else -> false
            }
        }

        binding.editSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                query = s?.toString()?.trim().orEmpty()
                render()
            }
        })

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                app.repository.observeDocuments().collect { documents ->
                    allDocuments = documents
                    render()
                }
            }
        }
    }

    private fun render() {
        val filtered = if (query.isEmpty()) allDocuments else allDocuments.filter {
            it.title.contains(query, ignoreCase = true)
        }
        adapter.submit(filtered)

        when {
            // Nothing stored at all: onboarding copy.
            allDocuments.isEmpty() -> {
                binding.txtEmpty.setText(R.string.empty_library)
                binding.txtEmpty.visibility = View.VISIBLE
                binding.txtEmptyHint.setText(R.string.empty_library_hint)
                binding.txtEmptyHint.visibility = View.VISIBLE
                binding.recycler.visibility = View.GONE
            }

            // Library has documents but the query matches none: hide the "start here" hint.
            filtered.isEmpty() -> {
                binding.txtEmpty.setText(R.string.search_no_results)
                binding.txtEmpty.visibility = View.VISIBLE
                binding.txtEmptyHint.visibility = View.GONE
                binding.recycler.visibility = View.GONE
            }

            else -> {
                binding.txtEmpty.visibility = View.GONE
                binding.txtEmptyHint.visibility = View.GONE
                binding.recycler.visibility = View.VISIBLE
            }
        }
    }

    override fun onDestroy() {
        menuDialog?.dismiss()
        renameDialog?.dismiss()
        deleteDialog?.dismiss()
        super.onDestroy()
    }

    private fun showDocumentMenu(document: DocumentEntity) {
        val options = arrayOf(getString(R.string.rename), getString(R.string.delete))
        menuDialog = AlertDialog.Builder(this)
            .setTitle(document.title)
            .setItems(options) { _, which ->
                when (which) {
                    0 -> showRenameDialog(document)
                    1 -> showDeleteDialog(document)
                }
            }
            .show()
    }

    private fun showRenameDialog(document: DocumentEntity) {
        val input = EditText(this).apply { setText(document.title) }
        renameDialog = AlertDialog.Builder(this)
            .setTitle(R.string.rename_title)
            .setView(input)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.save) { _, _ ->
                val title = input.text.toString().trim()
                if (title.isNotEmpty()) lifecycleScope.launch {
                    app.repository.rename(document.id, title)
                }
            }
            .show()
    }

    private fun showDeleteDialog(document: DocumentEntity) {
        deleteDialog = AlertDialog.Builder(this)
            .setTitle(R.string.delete_title)
            .setMessage(R.string.delete_message)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.delete) { _, _ ->
                lifecycleScope.launch { app.repository.deleteDocument(document.id) }
            }
            .show()
    }

    private fun importImages(uris: List<Uri>) {
        if (uris.isEmpty()) return
        lifecycleScope.launch {
            // Copying happens off the main thread; a file that fails to copy is removed here so a
            // partial import never leaves junk in the tmp directory.
            val files = withContext(Dispatchers.IO) {
                uris.mapNotNull { uri -> copyUriToTmp(uri) }
            }
            if (files.isEmpty()) {
                Toast.makeText(this@MainActivity, R.string.import_failed, Toast.LENGTH_LONG).show()
                return@launch
            }

            // createDocument only takes the first MAX_PAGES; say so instead of dropping silently.
            if (files.size > DocumentRepository.MAX_PAGES) {
                Toast.makeText(
                    this@MainActivity,
                    R.string.duplicate_page_limit,
                    Toast.LENGTH_LONG
                ).show()
            }

            val documentId = try {
                withContext(Dispatchers.IO) { app.repository.createDocument(null, files) }
            } catch (t: Throwable) {
                // createDocument may have consumed a prefix of the list before failing.
                withContext(NonCancellable + Dispatchers.IO) { files.forEach { it.delete() } }
                if (t is CancellationException) throw t
                Toast.makeText(this@MainActivity, R.string.import_failed, Toast.LENGTH_LONG).show()
                return@launch
            }

            // createDocument copies at most MAX_PAGES files and deletes the tmp source it copies,
            // so anything still on disk was skipped and would otherwise leak in tmp.
            withContext(Dispatchers.IO) {
                files.forEach { file -> if (file.exists()) file.delete() }
            }
            startActivity(ReviewActivity.newIntent(this@MainActivity, documentId))
        }
    }

    /** Copies [uri] into a fresh tmp file; returns null (and leaves nothing behind) on failure. */
    private fun copyUriToTmp(uri: Uri): File? {
        val file = app.paths.newTmpFile("import")
        return try {
            val copied = contentResolver.openInputStream(uri)?.use { input ->
                file.outputStream().use { output -> input.copyTo(output) }
                true
            }
            if (copied == true) {
                file
            } else {
                file.delete()
                null
            }
        } catch (t: Exception) {
            file.delete()
            null
        }
    }
}
