package com.essa.scanpro.ui.main

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.essa.scanpro.ScanProApp
import com.essa.scanpro.databinding.ActivityMainBinding
import com.essa.scanpro.ui.capture.CaptureActivity
import com.essa.scanpro.ui.review.ReviewActivity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private val app by lazy { application as ScanProApp }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.btnScan.setOnClickListener {
            startActivity(Intent(this, CaptureActivity::class.java))
        }

        // Temporary entry point until the library screen exists: the newest document is the
        // first row of the updatedAt DESC list.
        binding.btnOpenLast.setOnClickListener {
            lifecycleScope.launch {
                val documents = app.repository.observeDocuments().first()
                documents.firstOrNull()?.let {
                    startActivity(ReviewActivity.newIntent(this@MainActivity, it.id))
                }
            }
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                app.repository.observeDocuments().collect { documents ->
                    binding.txtCount.text = documents.size.toString()
                }
            }
        }
    }
}
