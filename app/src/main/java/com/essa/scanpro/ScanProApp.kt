package com.essa.scanpro

import android.app.Application
import com.essa.scanpro.data.DocumentRepository
import com.essa.scanpro.data.StoragePaths
import com.essa.scanpro.data.db.AppDatabase
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader

class ScanProApp : Application() {

    val paths: StoragePaths by lazy { StoragePaths(filesDir) }
    val database: AppDatabase by lazy { AppDatabase.create(this) }
    val repository: DocumentRepository by lazy {
        DocumentRepository(this, database.dao(), paths)
    }

    override fun onCreate() {
        super.onCreate()
        PDFBoxResourceLoader.init(applicationContext)
        paths.ensureDirs()
    }
}
