package com.essa.scanpro

import android.app.Application
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import com.essa.scanpro.data.DocumentRepository
import com.essa.scanpro.data.StoragePaths
import com.essa.scanpro.data.db.AppDatabase
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader

class ScanProApp : Application() {

    val paths: StoragePaths by lazy { StoragePaths(filesDir) }
    val database: AppDatabase by lazy { AppDatabase.create(this) }
    val repository: DocumentRepository by lazy {
        DocumentRepository(this, database, paths)
    }

    override fun onCreate() {
        super.onCreate()
        // The in-app language preference also governs the very first launch (Arabic by default),
        // so the locale is applied before any activity or resource is created.
        when (getSharedPreferences("settings", MODE_PRIVATE).getString("language", "ar")) {
            "en" -> AppCompatDelegate.setApplicationLocales(
                LocaleListCompat.forLanguageTags("en")
            )
            "system" -> AppCompatDelegate.setApplicationLocales(
                LocaleListCompat.getEmptyLocaleList()
            )
            else -> AppCompatDelegate.setApplicationLocales(
                LocaleListCompat.forLanguageTags("ar")
            )
        }
        PDFBoxResourceLoader.init(applicationContext)
        paths.ensureDirs()
    }
}
