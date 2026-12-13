package com.essa.scanpro.ui.capture

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.essa.scanpro.R
import com.essa.scanpro.ScanProApp
import com.essa.scanpro.databinding.ActivityCaptureBinding
import kotlinx.coroutines.launch
import java.io.File

class CaptureActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_TARGET_DOC_ID = "target_doc_id"
    }

    private lateinit var binding: ActivityCaptureBinding
    private val app by lazy { application as ScanProApp }
    private var imageCapture: ImageCapture? = null
    private var camera: androidx.camera.core.Camera? = null
    private val shots = mutableListOf<File>()
    private var torchOn = false

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) startCamera() else {
                Toast.makeText(this, R.string.camera_permission, Toast.LENGTH_LONG).show()
                finish()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityCaptureBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.btnClose.setOnClickListener { discardAndFinish() }
        binding.btnShutter.setOnClickListener { takeShot() }
        binding.btnFlash.setOnClickListener { toggleTorch() }
        binding.btnDone.setOnClickListener { finishWithShots() }

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            startCamera()
        } else {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    private fun startCamera() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            try {
                val provider = future.get()
                val preview = Preview.Builder().build().also {
                    it.setSurfaceProvider(binding.preview.surfaceProvider)
                }
                imageCapture = ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                    .build()
                provider.unbindAll()
                camera = provider.bindToLifecycle(
                    this,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    preview,
                    imageCapture
                )
            } catch (error: Exception) {
                Toast.makeText(this, R.string.camera_unavailable, Toast.LENGTH_LONG).show()
                finish()
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun takeShot() {
        val capture = imageCapture ?: return
        val target = app.paths.newTmpFile("cap")
        val options = ImageCapture.OutputFileOptions.Builder(target).build()
        capture.takePicture(
            options,
            ContextCompat.getMainExecutor(this),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                    shots.add(target)
                    binding.txtCount.text = shots.size.toString()
                }

                override fun onError(exception: ImageCaptureException) {
                    Toast.makeText(this@CaptureActivity, R.string.error_generic, Toast.LENGTH_SHORT).show()
                }
            }
        )
    }

    private fun toggleTorch() {
        val control = camera?.cameraControl ?: return
        control.enableTorch(!torchOn)
        torchOn = !torchOn
    }

    private fun finishWithShots() {
        if (shots.isEmpty()) {
            finish()
            return
        }
        val targetDocId = intent.getStringExtra(EXTRA_TARGET_DOC_ID)
        lifecycleScope.launch {
            try {
                if (targetDocId == null) {
                    app.repository.createDocument(null, shots.toList())
                } else {
                    shots.forEach { app.repository.addPage(targetDocId, it) }
                }
                Toast.makeText(this@CaptureActivity, R.string.doc_created, Toast.LENGTH_SHORT).show()
                setResult(RESULT_OK)
                finish()
            } catch (error: Exception) {
                Toast.makeText(this@CaptureActivity, R.string.error_generic, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun discardAndFinish() {
        shots.forEach { it.delete() }
        finish()
    }
}
