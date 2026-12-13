package com.essa.scanpro.ui.signature

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.essa.scanpro.R
import com.essa.scanpro.ScanProApp
import com.essa.scanpro.databinding.ActivitySignatureBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

class SignatureActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_SIGNATURE_FILE = "signature_file"
        fun newIntent(context: Context): Intent = Intent(context, SignatureActivity::class.java)
    }

    private lateinit var binding: ActivitySignatureBinding
    private val app by lazy { application as ScanProApp }

    /** Re-entrancy guard: the PNG encode runs off the main thread, so a double tap could race. */
    private var saving = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySignatureBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.btnClear.setOnClickListener { binding.canvas.clear() }
        binding.btnSave.setOnClickListener {
            if (saving) return@setOnClickListener
            saving = true
            binding.btnSave.isEnabled = false
            lifecycleScope.launch {
                // Rasterise on the main thread (it touches the view), write the file off it.
                val bitmap = binding.canvas.toBitmap()
                val name = "sig_${UUID.randomUUID()}.png"
                try {
                    withContext(Dispatchers.IO) {
                        val target = app.paths.signatureFile(name)
                        target.parentFile?.mkdirs()
                        target.outputStream().use {
                            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
                        }
                    }
                    Toast.makeText(this@SignatureActivity, R.string.signature_saved, Toast.LENGTH_SHORT)
                        .show()
                    setResult(RESULT_OK, Intent().putExtra(EXTRA_SIGNATURE_FILE, name))
                    finish()
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    // Rotation or exit cancelled the save; onDestroy is already tearing down.
                    throw cancelled
                } catch (error: Throwable) {
                    // A full or read-only storage must not close the screen and lose the drawing.
                    Toast.makeText(
                        this@SignatureActivity,
                        R.string.signature_save_failed,
                        Toast.LENGTH_LONG
                    ).show()
                } finally {
                    bitmap.recycle()
                    saving = false
                    binding.btnSave.isEnabled = true
                }
            }
        }
    }
}
