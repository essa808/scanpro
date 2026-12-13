package com.essa.scanpro.ui.signature

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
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
        const val EXTRA_SIGNATURE_COLOR = "signature_color"
        fun newIntent(context: Context): Intent = Intent(context, SignatureActivity::class.java)
    }

    private lateinit var binding: ActivitySignatureBinding
    private val app by lazy { application as ScanProApp }

    /** Ink colour chosen from the palette; black is the default and needs no stored tint. */
    private var inkColor = Color.BLACK

    /** Re-entrancy guard: the PNG encode runs off the main thread, so a double tap could race. */
    private var saving = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySignatureBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.btnClear.setOnClickListener { binding.canvas.clear() }
        binding.btnColorBlack.setOnClickListener { selectColor(Color.BLACK) }
        binding.btnColorBlue.setOnClickListener { selectColor(Color.parseColor("#1565C0")) }
        binding.btnColorRed.setOnClickListener { selectColor(Color.parseColor("#C62828")) }
        binding.btnColorGreen.setOnClickListener { selectColor(Color.parseColor("#2E7D32")) }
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
                    // Black is baked into the PNG; other inks are also recorded so a later
                    // recolour can tint the alpha mask.
                    setResult(
                        RESULT_OK,
                        Intent()
                            .putExtra(EXTRA_SIGNATURE_FILE, name)
                            .putExtra(
                                EXTRA_SIGNATURE_COLOR,
                                if (inkColor == Color.BLACK) 0 else inkColor
                            )
                    )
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
        selectColor(inkColor)
    }

    private fun selectColor(color: Int) {
        inkColor = color
        binding.canvas.setStrokeColor(color)
        val palette = mapOf(
            binding.btnColorBlack to Color.BLACK,
            binding.btnColorBlue to Color.parseColor("#1565C0"),
            binding.btnColorRed to Color.parseColor("#C62828"),
            binding.btnColorGreen to Color.parseColor("#2E7D32")
        )
        // Dim the unselected swatches so the active ink is obvious.
        palette.forEach { (button, value) -> button.alpha = if (value == color) 1f else 0.55f }
    }
}
