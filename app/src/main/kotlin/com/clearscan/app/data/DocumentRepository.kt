package com.clearscan.app.data

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import com.clearscan.app.engine.ImageProcessor
import com.clearscan.app.engine.OcrEngine
import com.clearscan.app.engine.PdfExporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

class DocumentRepository(
    private val context: Context,
    private val dbHelper: ClearScanDatabase,
    val storage: StorageManager,
    val preferences: PreferencesManager,
    val ocrEngine: OcrEngine,
) {
    private val _folders = MutableStateFlow<List<ScanFolder>>(emptyList())
    val folders: StateFlow<List<ScanFolder>> = _folders.asStateFlow()

    private val _documents = MutableStateFlow<List<ScanDocument>>(emptyList())
    val documents: StateFlow<List<ScanDocument>> = _documents.asStateFlow()

    /**
     * In-memory staging queue for freshly captured / imported pages before they are saved.
     */
    private val _pendingCaptures = MutableStateFlow<List<PendingCaptureItem>>(emptyList())
    val pendingCaptures: StateFlow<List<PendingCaptureItem>> = _pendingCaptures.asStateFlow()

    /**
     * If non-null, newly finalized captures append to this existing document instead of creating a new one.
     */
    private val _targetDocumentId = MutableStateFlow<String?>(null)
    val targetDocumentId: StateFlow<String?> = _targetDocumentId.asStateFlow()

    suspend fun refreshAll() = withContext(Dispatchers.IO) {
        _folders.value = readFoldersFromDb()
        _documents.value = readDocumentsFromDb()
    }

    fun startCaptureSession(targetDocId: String? = null) {
        clearPendingCaptures()
        _targetDocumentId.value = targetDocId
    }

    suspend fun stageRawCaptureFile(tempFile: File): PendingCaptureItem? = withContext(Dispatchers.IO) {
        val normalized = ImageProcessor.normalizeCapturedFileInPlace(tempFile)
        if (!normalized) return@withContext null
        val previewBitmap = ImageProcessor.decodeSampled(tempFile, 480)
        val detectedCorners = previewBitmap?.let {
            val quad = ImageProcessor.detectDocumentCorners(it)
            it.recycle()
            quad
        } ?: QuadPoints.DEFAULT_INSET

        val item = PendingCaptureItem(
            tempId = UUID.randomUUID().toString(),
            rawFilePath = tempFile.absolutePath,
            corners = detectedCorners,
            filter = preferences.settings.value.defaultFilter,
        )
        _pendingCaptures.value = _pendingCaptures.value + item
        item
    }

    suspend fun stageGalleryUris(uris: List<Uri>, targetDocId: String? = null): List<PendingCaptureItem> =
        withContext(Dispatchers.IO) {
            if (targetDocId != null) {
                _targetDocumentId.value = targetDocId
            }
            val added = mutableListOf<PendingCaptureItem>()
            for (uri in uris) {
                val tempFile = storage.createTempCaptureFile()
                if (ImageProcessor.importUriToFile(context, uri, tempFile)) {
                    val previewBitmap = ImageProcessor.decodeSampled(tempFile, 480)
                    val detectedCorners = previewBitmap?.let {
                        val quad = ImageProcessor.detectDocumentCorners(it)
                        it.recycle()
                        quad
                    } ?: QuadPoints.DEFAULT_INSET

                    val item = PendingCaptureItem(
                        tempId = UUID.randomUUID().toString(),
                        rawFilePath = tempFile.absolutePath,
                        corners = detectedCorners,
                        filter = preferences.settings.value.defaultFilter,
                    )
                    added.add(item)
                } else {
                    tempFile.delete()
                }
            }
            if (added.isNotEmpty()) {
                _pendingCaptures.value = _pendingCaptures.value + added
            }
            added
        }

    fun updatePendingCapture(updated: PendingCaptureItem) {
        _pendingCaptures.value = _pendingCaptures.value.map {
            if (it.tempId == updated.tempId) updated else it
        }
    }

    fun removePendingCapture(tempId: String) {
        val target = _pendingCaptures.value.firstOrNull { it.tempId == tempId }
        _pendingCaptures.value = _pendingCaptures.value.filterNot { it.tempId == tempId }
        if (target != null) {
            storage.deleteTempFiles(listOf(target.rawFilePath))
        }
    }

    fun clearPendingCaptures() {
        val paths = _pendingCaptures.value.map { it.rawFilePath }
        _pendingCaptures.value = emptyList()
        _targetDocumentId.value = null
        storage.deleteTempFiles(paths)
    }

    /**
     * Commits all pending captures into either a brand-new document or appends to [targetDocumentId].
     * Returns the saved Document ID.
     */
    suspend fun commitPendingCaptures(
        titleOverride: String? = null,
        folderId: String? = null,
    ): String? = withContext(Dispatchers.IO) {
        val items = _pendingCaptures.value
        if (items.isEmpty()) return@withContext null

        val existingDocId = _targetDocumentId.value
        val now = System.currentTimeMillis()
        val db = dbHelper.writableDatabase

        val docId: String
        var nextPageIndex: Int

        if (existingDocId != null && documentExists(existingDocId)) {
            docId = existingDocId
            nextPageIndex = getNextPageIndex(docId)
            db.update(
                "documents",
                ContentValues().apply { put("updated_at", now) },
                "id = ?",
                arrayOf(docId),
            )
        } else {
            docId = UUID.randomUUID().toString()
            nextPageIndex = 0
            val defaultTitle = titleOverride?.trim().takeIf { !it.isNullOrBlank() }
                ?: generateDefaultTitle(now)
            db.insert(
                "documents",
                null,
                ContentValues().apply {
                    put("id", docId)
                    put("title", defaultTitle)
                    if (folderId != null) put("folder_id", folderId) else putNull("folder_id")
                    put("created_at", now)
                    put("updated_at", now)
                },
            )
        }

        val tempFilesToClean = mutableListOf<String>()
        for (item in items) {
            val pageId = UUID.randomUUID().toString()
            val rawSource = File(item.rawFilePath)
            if (!rawSource.exists()) continue

            val rawDest = storage.copyFileToRaw(rawSource, pageId)
            val procDest = storage.processedFileForPage(pageId)
            val thumbDest = storage.thumbnailFileForPage(pageId)

            val rendered = ImageProcessor.renderProcessedPage(
                rawFile = rawDest,
                corners = item.corners,
                rotationDegrees = item.rotationDegrees,
                filter = item.filter,
                brightness = item.brightness,
                contrast = item.contrast,
            )
            if (rendered != null) {
                storage.saveBitmapJpeg(rendered, procDest, quality = 92)
                val thumb = ImageProcessor.createThumbnail(rendered)
                storage.saveBitmapJpeg(thumb, thumbDest, quality = 84)
                thumb.recycle()
                rendered.recycle()
            } else {
                rawDest.copyTo(procDest, overwrite = true)
                rawDest.copyTo(thumbDest, overwrite = true)
            }

            db.insert(
                "pages",
                null,
                ContentValues().apply {
                    put("id", pageId)
                    put("document_id", docId)
                    put("page_index", nextPageIndex++)
                    put("raw_image_path", rawDest.absolutePath)
                    put("processed_image_path", procDest.absolutePath)
                    put("thumbnail_path", thumbDest.absolutePath)
                    put("corners", item.corners.encode())
                    put("rotation_degrees", item.rotationDegrees)
                    put("filter", item.filter.name)
                    put("brightness", item.brightness)
                    put("contrast", item.contrast)
                    put("ocr_text", "")
                    put("updated_at", now)
                },
            )
            tempFilesToClean.add(item.rawFilePath)
        }

        _pendingCaptures.value = emptyList()
        _targetDocumentId.value = null
        storage.deleteTempFiles(tempFilesToClean)

        refreshAll()
        docId
    }

    /**
     * Non-destructively re-renders an existing page from its untouched raw image with new crop/filter/rotation.
     */
    suspend fun updateExistingPage(
        pageId: String,
        corners: QuadPoints,
        rotationDegrees: Int,
        filter: ScanFilter,
        brightness: Float,
        contrast: Float,
    ): Boolean = withContext(Dispatchers.IO) {
        val page = findPageById(pageId) ?: return@withContext false
        val rawFile = File(page.rawImagePath)
        if (!rawFile.exists()) return@withContext false

        val rendered = ImageProcessor.renderProcessedPage(
            rawFile = rawFile,
            corners = corners,
            rotationDegrees = rotationDegrees,
            filter = filter,
            brightness = brightness,
            contrast = contrast,
        ) ?: return@withContext false

        val procFile = File(page.processedImagePath)
        val thumbFile = File(page.thumbnailPath)
        storage.saveBitmapJpeg(rendered, procFile, quality = 92)
        val thumb = ImageProcessor.createThumbnail(rendered)
        storage.saveBitmapJpeg(thumb, thumbFile, quality = 84)
        thumb.recycle()
        rendered.recycle()

        PageBitmapCache.invalidatePath(procFile.absolutePath)
        PageBitmapCache.invalidatePath(thumbFile.absolutePath)

        val now = System.currentTimeMillis()
        val db = dbHelper.writableDatabase
        db.update(
            "pages",
            ContentValues().apply {
                put("corners", corners.encode())
                put("rotation_degrees", rotationDegrees)
                put("filter", filter.name)
                put("brightness", brightness)
                put("contrast", contrast)
                put("updated_at", now)
            },
            "id = ?",
            arrayOf(pageId),
        )
        db.update(
            "documents",
            ContentValues().apply { put("updated_at", now) },
            "id = ?",
            arrayOf(page.documentId),
        )
        refreshAll()
        true
    }

    suspend fun runOcrOnPage(pageId: String): String = withContext(Dispatchers.IO) {
        val page = findPageById(pageId) ?: return@withContext ""
        val extracted = ocrEngine.extractTextFromFile(File(page.processedImagePath))
        savePageOcrText(pageId, extracted)
        extracted
    }

    suspend fun savePageOcrText(pageId: String, text: String) = withContext(Dispatchers.IO) {
        val page = findPageById(pageId) ?: return@withContext
        val now = System.currentTimeMillis()
        val db = dbHelper.writableDatabase
        db.update(
            "pages",
            ContentValues().apply {
                put("ocr_text", text)
                put("updated_at", now)
            },
            "id = ?",
            arrayOf(pageId),
        )
        db.update(
            "documents",
            ContentValues().apply { put("updated_at", now) },
            "id = ?",
            arrayOf(page.documentId),
        )
        refreshAll()
    }

    suspend fun renameDocument(documentId: String, newTitle: String) = withContext(Dispatchers.IO) {
        val clean = newTitle.trim()
        if (clean.isBlank()) return@withContext
        dbHelper.writableDatabase.update(
            "documents",
            ContentValues().apply {
                put("title", clean)
                put("updated_at", System.currentTimeMillis())
            },
            "id = ?",
            arrayOf(documentId),
        )
        refreshAll()
    }

    suspend fun moveDocumentToFolder(documentId: String, folderId: String?) = withContext(Dispatchers.IO) {
        dbHelper.writableDatabase.update(
            "documents",
            ContentValues().apply {
                if (folderId != null) put("folder_id", folderId) else putNull("folder_id")
                put("updated_at", System.currentTimeMillis())
            },
            "id = ?",
            arrayOf(documentId),
        )
        refreshAll()
    }

    suspend fun deleteDocument(documentId: String) = withContext(Dispatchers.IO) {
        val doc = _documents.value.firstOrNull { it.id == documentId }
        doc?.pages?.forEach { page ->
            PageBitmapCache.invalidatePath(page.processedImagePath)
            PageBitmapCache.invalidatePath(page.thumbnailPath)
            storage.deletePageFiles(page)
        }
        dbHelper.writableDatabase.delete("documents", "id = ?", arrayOf(documentId))
        refreshAll()
    }

    suspend fun deletePage(documentId: String, pageId: String): Boolean = withContext(Dispatchers.IO) {
        val doc = _documents.value.firstOrNull { it.id == documentId } ?: return@withContext false
        val page = doc.pages.firstOrNull { it.id == pageId } ?: return@withContext false
        PageBitmapCache.invalidatePath(page.processedImagePath)
        PageBitmapCache.invalidatePath(page.thumbnailPath)
        storage.deletePageFiles(page)

        val db = dbHelper.writableDatabase
        db.delete("pages", "id = ?", arrayOf(pageId))

        val remaining = doc.pages.filterNot { it.id == pageId }
        if (remaining.isEmpty()) {
            db.delete("documents", "id = ?", arrayOf(documentId))
            refreshAll()
            return@withContext true // document itself was deleted
        } else {
            remaining.forEachIndexed { idx, p ->
                db.update(
                    "pages",
                    ContentValues().apply { put("page_index", idx) },
                    "id = ?",
                    arrayOf(p.id),
                )
            }
            db.update(
                "documents",
                ContentValues().apply { put("updated_at", System.currentTimeMillis()) },
                "id = ?",
                arrayOf(documentId),
            )
            refreshAll()
            return@withContext false
        }
    }

    suspend fun reorderPage(documentId: String, fromIndex: Int, toIndex: Int) = withContext(Dispatchers.IO) {
        val doc = _documents.value.firstOrNull { it.id == documentId } ?: return@withContext
        if (fromIndex !in doc.pages.indices || toIndex !in doc.pages.indices || fromIndex == toIndex) {
            return@withContext
        }
        val mutable = doc.pages.toMutableList()
        val moved = mutable.removeAt(fromIndex)
        mutable.add(toIndex, moved)

        val db = dbHelper.writableDatabase
        db.beginTransaction()
        try {
            mutable.forEachIndexed { idx, p ->
                db.update(
                    "pages",
                    ContentValues().apply { put("page_index", idx) },
                    "id = ?",
                    arrayOf(p.id),
                )
            }
            db.update(
                "documents",
                ContentValues().apply { put("updated_at", System.currentTimeMillis()) },
                "id = ?",
                arrayOf(documentId),
            )
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        refreshAll()
    }

    suspend fun createFolder(name: String, colorHex: Long): ScanFolder? = withContext(Dispatchers.IO) {
        val clean = name.trim()
        if (clean.isBlank()) return@withContext null
        val folder = ScanFolder(
            id = "folder_${UUID.randomUUID()}",
            name = clean,
            colorHex = colorHex,
            createdAt = System.currentTimeMillis(),
        )
        dbHelper.writableDatabase.insert(
            "folders",
            null,
            ContentValues().apply {
                put("id", folder.id)
                put("name", folder.name)
                put("color_hex", folder.colorHex)
                put("created_at", folder.createdAt)
            },
        )
        refreshAll()
        folder
    }

    suspend fun deleteFolder(folderId: String) = withContext(Dispatchers.IO) {
        dbHelper.writableDatabase.delete("folders", "id = ?", arrayOf(folderId))
        refreshAll()
    }

    suspend fun exportDocumentPdfToCache(documentId: String, options: PdfExportOptions): File? =
        withContext(Dispatchers.IO) {
            val doc = _documents.value.firstOrNull { it.id == documentId } ?: return@withContext null
            if (doc.pages.isEmpty()) return@withContext null
            val outFile = storage.createExportFile(options.fileName.ifBlank { doc.title }, "pdf")
            PdfExporter.exportToFile(doc.pages, options, outFile)
            outFile
        }

    suspend fun exportDocumentPdfToUri(documentId: String, options: PdfExportOptions, targetUri: Uri): Boolean =
        withContext(Dispatchers.IO) {
            val doc = _documents.value.firstOrNull { it.id == documentId } ?: return@withContext false
            if (doc.pages.isEmpty()) return@withContext false
            try {
                context.contentResolver.openOutputStream(targetUri)?.use { out ->
                    PdfExporter.exportToStream(doc.pages, options, out)
                } ?: return@withContext false
                true
            } catch (_: Exception) {
                false
            }
        }

    fun getDocumentById(documentId: String): ScanDocument? =
        _documents.value.firstOrNull { it.id == documentId }

    fun findPageById(pageId: String): ScanPage? =
        _documents.value.asSequence().flatMap { it.pages.asSequence() }.firstOrNull { it.id == pageId }

    private fun documentExists(documentId: String): Boolean {
        dbHelper.readableDatabase.rawQuery(
            "SELECT 1 FROM documents WHERE id = ? LIMIT 1",
            arrayOf(documentId),
        ).use { cursor ->
            return cursor.moveToFirst()
        }
    }

    private fun getNextPageIndex(documentId: String): Int {
        dbHelper.readableDatabase.rawQuery(
            "SELECT COALESCE(MAX(page_index), -1) + 1 FROM pages WHERE document_id = ?",
            arrayOf(documentId),
        ).use { cursor ->
            return if (cursor.moveToFirst()) cursor.getInt(0) else 0
        }
    }

    private fun readFoldersFromDb(): List<ScanFolder> {
        val result = mutableListOf<ScanFolder>()
        dbHelper.readableDatabase.rawQuery(
            "SELECT id, name, color_hex, created_at FROM folders ORDER BY created_at ASC",
            null,
        ).use { c ->
            while (c.moveToNext()) {
                result.add(
                    ScanFolder(
                        id = c.getString(0),
                        name = c.getString(1),
                        colorHex = c.getLong(2),
                        createdAt = c.getLong(3),
                    ),
                )
            }
        }
        return result
    }

    private fun readDocumentsFromDb(): List<ScanDocument> {
        val pagesByDoc = mutableMapOf<String, MutableList<ScanPage>>()
        dbHelper.readableDatabase.rawQuery(
            """
            SELECT id, document_id, page_index, raw_image_path, processed_image_path,
                   thumbnail_path, corners, rotation_degrees, filter, brightness,
                   contrast, ocr_text, updated_at
            FROM pages
            ORDER BY page_index ASC
            """.trimIndent(),
            null,
        ).use { c ->
            while (c.moveToNext()) {
                val docId = c.getString(1)
                val filterEnum = runCatching { ScanFilter.valueOf(c.getString(8)) }
                    .getOrDefault(ScanFilter.MAGIC_COLOR)
                val page = ScanPage(
                    id = c.getString(0),
                    documentId = docId,
                    pageIndex = c.getInt(2),
                    rawImagePath = c.getString(3),
                    processedImagePath = c.getString(4),
                    thumbnailPath = c.getString(5),
                    corners = QuadPoints.decode(c.getString(6)),
                    rotationDegrees = c.getInt(7),
                    filter = filterEnum,
                    brightness = c.getFloat(9),
                    contrast = c.getFloat(10),
                    ocrText = c.getString(11) ?: "",
                    updatedAt = c.getLong(12),
                )
                pagesByDoc.getOrPut(docId) { mutableListOf() }.add(page)
            }
        }

        val docs = mutableListOf<ScanDocument>()
        dbHelper.readableDatabase.rawQuery(
            "SELECT id, title, folder_id, created_at, updated_at FROM documents ORDER BY updated_at DESC",
            null,
        ).use { c ->
            while (c.moveToNext()) {
                val id = c.getString(0)
                docs.add(
                    ScanDocument(
                        id = id,
                        title = c.getString(1),
                        folderId = if (c.isNull(2)) null else c.getString(2),
                        createdAt = c.getLong(3),
                        updatedAt = c.getLong(4),
                        pages = pagesByDoc[id]?.toList() ?: emptyList(),
                    ),
                )
            }
        }
        return docs
    }

    private fun generateDefaultTitle(timestampMs: Long): String {
        val formatter = SimpleDateFormat("MMM d, HH:mm", Locale.getDefault())
        return "Scan ${formatter.format(Date(timestampMs))}"
    }
}
