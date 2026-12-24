package com.clearscan.app.data

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

class StorageManager(private val context: Context) {
    private val scansDir: File
        get() = File(context.filesDir, "scans").apply { if (!exists()) mkdirs() }

    private val tempDir: File
        get() = File(context.cacheDir, "temp_captures").apply { if (!exists()) mkdirs() }

    private val exportsDir: File
        get() = File(context.cacheDir, "exports").apply { if (!exists()) mkdirs() }

    fun createTempCaptureFile(): File =
        File(tempDir, "cap_${UUID.randomUUID()}.jpg")

    fun rawFileForPage(pageId: String): File =
        File(scansDir, "raw_$pageId.jpg")

    fun processedFileForPage(pageId: String): File =
        File(scansDir, "proc_$pageId.jpg")

    fun thumbnailFileForPage(pageId: String): File =
        File(scansDir, "thumb_$pageId.jpg")

    fun createExportFile(baseName: String, extension: String): File {
        val sanitized = baseName
            .trim()
            .replace(Regex("[^a-zA-Z0-9._ -]"), "_")
            .replace(Regex("\\s+"), "_")
            .take(64)
            .ifBlank { "ClearScan_Document" }
        return File(exportsDir, "$sanitized.$extension")
    }

    fun getShareUri(file: File): Uri =
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)

    fun saveBitmapJpeg(bitmap: Bitmap, targetFile: File, quality: Int = 90) {
        targetFile.parentFile?.mkdirs()
        FileOutputStream(targetFile).use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
        }
    }

    fun copyFileToRaw(sourceFile: File, pageId: String): File {
        val destination = rawFileForPage(pageId)
        sourceFile.copyTo(destination, overwrite = true)
        return destination
    }

    fun deletePageFiles(page: ScanPage) {
        File(page.rawImagePath).delete()
        File(page.processedImagePath).delete()
        File(page.thumbnailPath).delete()
    }

    fun deleteTempFiles(paths: List<String>) {
        paths.forEach { path ->
            val f = File(path)
            if (f.absolutePath.startsWith(tempDir.absolutePath)) {
                f.delete()
            }
        }
    }

    fun clearExportsAndTempCache(): Long {
        var freed = 0L
        listOf(exportsDir, tempDir).forEach { dir ->
            dir.listFiles()?.forEach { file ->
                freed += file.length()
                file.delete()
            }
        }
        return freed
    }

    fun calculateScansStorageBytes(): Long =
        scansDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    fun calculateCacheStorageBytes(): Long =
        (exportsDir.walkTopDown() + tempDir.walkTopDown()).filter { it.isFile }.sumOf { it.length() }
}
