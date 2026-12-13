package com.essa.scanpro.ui.ocr

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.essa.scanpro.R
import com.essa.scanpro.ScanProApp
import com.essa.scanpro.databinding.ActivityOcrResultBinding
import com.essa.scanpro.pdf.PdfExporter
import com.essa.scanpro.util.ShareUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Shows recognised text and lets the user copy it or save it as a plain-text file. */
class OcrResultActivity : AppCompatActivity() {

    companion object {
        private const val EXTRA_TEXT = "text"

        fun newIntent(context: Context, text: String): Intent =
            Intent(context, OcrResultActivity::class.java).putExtra(EXTRA_TEXT, text)
    }

    private lateinit var binding: ActivityOcrResultBinding
    private val app by lazy { application as ScanProApp }
    private var text: String = ""

    /** Guards the save button so a double tap cannot write two files. */
    private var saving = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityOcrResultBinding.inflate(layoutInflater)
        setContentView(binding.root)
        text = intent.getStringExtra(EXTRA_TEXT).orEmpty()
        binding.txtResult.text = text

        binding.btnCopy.setOnClickListener {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText(getString(R.string.ocr), text))
            Toast.makeText(this, R.string.copied, Toast.LENGTH_SHORT).show()
        }

        binding.btnSaveTxt.setOnClickListener { saveTxt() }

        binding.btnShareText.setOnClickListener {
            // A device with no target app (or a broken FileProvider) must not crash the screen.
            val shared = runCatching { ShareUtils.shareText(this, text) }.isSuccess
            if (!shared) {
                Toast.makeText(this, R.string.share_failed, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun saveTxt() {
        if (saving) return
        saving = true
        binding.btnSaveTxt.isEnabled = false

        lifecycleScope.launch {
            // Disk work stays off the main thread; a full or read-only export dir is a normal
            // outcome to report, not a crash.
            val saved = withContext(Dispatchers.IO) {
                runCatching {
                    // A timestamped name is recognisable later, and uniqueOutput keeps a second
                    // save of the same second from overwriting the first.
                    val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                    val file = PdfExporter.uniqueOutput(app.paths.exportsDir, "ocr_$stamp", "txt")
                    file.parentFile?.mkdirs()
                    file.writeText(text)
                }.isSuccess
            }
            if (saved) {
                Toast.makeText(this@OcrResultActivity, R.string.txt_saved, Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this@OcrResultActivity, R.string.txt_save_failed, Toast.LENGTH_LONG)
                    .show()
            }
            saving = false
            binding.btnSaveTxt.isEnabled = true
        }
    }
}
