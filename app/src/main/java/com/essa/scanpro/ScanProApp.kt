package com.essa.scanpro

import android.app.Application
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader

class ScanProApp : Application() {
    override fun onCreate() {
        super.onCreate()
        PDFBoxResourceLoader.init(applicationContext)
    }
}
