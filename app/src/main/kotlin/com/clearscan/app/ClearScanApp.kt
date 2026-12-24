package com.clearscan.app

import android.app.Application
import com.clearscan.app.data.ClearScanDatabase
import com.clearscan.app.data.DocumentRepository
import com.clearscan.app.data.PreferencesManager
import com.clearscan.app.data.StorageManager
import com.clearscan.app.engine.OcrEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class ClearScanApp : Application() {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    lateinit var repository: DocumentRepository
        private set

    override fun onCreate() {
        super.onCreate()
        val db = ClearScanDatabase(this)
        val storage = StorageManager(this)
        val prefs = PreferencesManager(this)
        val ocr = OcrEngine()
        repository = DocumentRepository(
            context = this,
            dbHelper = db,
            storage = storage,
            preferences = prefs,
            ocrEngine = ocr,
        )
        appScope.launch {
            repository.refreshAll()
        }
    }
}
