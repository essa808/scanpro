package com.essa.scanpro.ui.signature

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.essa.scanpro.R
import com.essa.scanpro.ScanProApp
import com.essa.scanpro.databinding.ActivitySignatureBinding
import java.util.UUID

class SignatureActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_SIGNATURE_FILE = "signature_file"
        fun newIntent(context: Context): Intent = Intent(context, SignatureActivity::class.java)
    }

    private lateinit var binding: ActivitySignatureBinding
    private val app by lazy { application as ScanProApp }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySignatureBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.btnClear.setOnClickListener { binding.canvas.clear() }
        binding.btnSave.setOnClickListener {
            val bitmap = binding.canvas.toBitmap()
            val name = "sig_${UUID.randomUUID()}.png"
            val target = app.paths.signatureFile(name)
            target.parentFile?.mkdirs()
            target.outputStream().use { stream ->
                bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, stream)
            }
            Toast.makeText(this, R.string.signature_saved, Toast.LENGTH_SHORT).show()
            setResult(RESULT_OK, Intent().putExtra(EXTRA_SIGNATURE_FILE, name))
            finish()
        }
    }
}
