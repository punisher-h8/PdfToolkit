package com.wisam.pdftoolkit

import android.app.Application
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import kotlin.concurrent.thread

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        PDFBoxResourceLoader.init(applicationContext)
        thread { runCatching { Files.cleanup(applicationContext) } }
    }
}
