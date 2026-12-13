package com.essa.scanpro.ui.capture

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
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
import com.essa.scanpro.data.DocumentRepository
import com.essa.scanpro.databinding.ActivityCaptureBinding
import com.essa.scanpro.ui.review.ReviewActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.io.File

class CaptureActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_TARGET_DOC_ID = "target_doc_id"

        private const val STATE_SHOT_PATHS = "state_shot_paths"
        private const val STATE_SHOT_COUNT = "state_shot_count"
    }

    private lateinit var binding: ActivityCaptureBinding
    private val app by lazy { application as ScanProApp }
    private var imageCapture: ImageCapture? = null
    private var camera: androidx.camera.core.Camera? = null
    private val shots = mutableListOf<File>()
    private var saving = false
    private var torchOn = false

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) startCamera() else {
                Toast.makeText(this, R.string.camera_permission, Toast.LENGTH_LONG).show()
                finish()
            }
        }

    // Back must run the discard routine so captured tmp files are never orphaned.
    private val backCallback = object : OnBackPressedCallback(true) {
        override fun handleOnBackPressed() {
            discardAndFinish()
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
        onBackPressedDispatcher.addCallback(this, backCallback)

        val restoredCount = restoreShots(savedInstanceState)
        binding.txtCount.text = restoredCount.toString()

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            startCamera()
        } else {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    /** Restores the shot list and the displayed counter across a configuration change. */
    private fun restoreShots(savedInstanceState: Bundle?): Int {
        if (savedInstanceState == null) return 0
        savedInstanceState.getStringArrayList(STATE_SHOT_PATHS)?.forEach { path ->
            shots.add(File(path))
        }
        return savedInstanceState.getInt(STATE_SHOT_COUNT, shots.size)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putStringArrayList(STATE_SHOT_PATHS, ArrayList(shots.map { it.absolutePath }))
        outState.putInt(STATE_SHOT_COUNT, shots.size)
    }

    override fun onDestroy() {
        // A configuration change keeps the files: the recreated instance restores the paths.
        if (isFinishing) {
            shots.forEach { file -> if (file.exists()) file.delete() }
            shots.clear()
        }
        super.onDestroy()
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
        if (saving) return
        if (shots.size >= DocumentRepository.MAX_PAGES) {
            Toast.makeText(this, R.string.duplicate_page_limit, Toast.LENGTH_SHORT).show()
            return
        }
        val capture = imageCapture ?: return
        val target = app.paths.newTmpFile("cap")
        val options = ImageCapture.OutputFileOptions.Builder(target).build()
        capture.takePicture(
            options,
            ContextCompat.getMainExecutor(this),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                    if (isDestroyed) {
                        // Nobody can own this file any more: do not leak it into tmp.
                        target.delete()
                        return
                    }
                    shots.add(target)
                    binding.txtCount.text = shots.size.toString()
                }

                override fun onError(exception: ImageCaptureException) {
                    // A failed capture must not leave its pre-created target behind.
                    if (target.exists()) target.delete()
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
        if (saving) return
        if (shots.isEmpty()) {
            finish()
            return
        }
        if (shots.size > DocumentRepository.MAX_PAGES) {
            Toast.makeText(this, R.string.duplicate_page_limit, Toast.LENGTH_SHORT).show()
            return
        }
        val targetDocId = intent.getStringExtra(EXTRA_TARGET_DOC_ID)
        val batch = shots.toList()
        setSaving(true)
        lifecycleScope.launch {
            try {
                val createdId = if (targetDocId == null) {
                    app.repository.createDocument(null, batch)
                } else {
                    val existing = app.repository.pages(targetDocId)
                    if (existing.size + batch.size > DocumentRepository.MAX_PAGES) {
                        // All-or-nothing: nothing was added and the shots stay on disk.
                        Toast.makeText(
                            this@CaptureActivity,
                            R.string.duplicate_page_limit,
                            Toast.LENGTH_SHORT
                        ).show()
                        setSaving(false)
                        return@launch
                    }
                    batch.forEach { app.repository.addPage(targetDocId, it) }
                    null
                }
                Toast.makeText(this@CaptureActivity, R.string.doc_created, Toast.LENGTH_SHORT).show()
                setResult(RESULT_OK)
                // A brand new document goes straight to review; pages added to an existing
                // document are picked up by the review screen that launched us.
                if (createdId != null) {
                    startActivity(ReviewActivity.newIntent(this@CaptureActivity, createdId))
                }
                finish()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                // Never strand the user on a dead screen, and never allow a replay of
                // shots the repository may already have consumed.
                batch.forEach { file -> if (file.exists()) file.delete() }
                shots.clear()
                binding.txtCount.text = "0"
                setSaving(false)
                Toast.makeText(this@CaptureActivity, R.string.error_generic, Toast.LENGTH_LONG).show()
                finish()
            }
        }
    }

    private fun setSaving(value: Boolean) {
        saving = value
        binding.btnShutter.isEnabled = !value
        binding.btnDone.isEnabled = !value
    }

    private fun discardAndFinish() {
        // Deleting while the save coroutine is copying the same files would corrupt it.
        if (saving) return
        shots.forEach { file -> if (file.exists()) file.delete() }
        shots.clear()
        binding.txtCount.text = "0"
        finish()
    }
}
