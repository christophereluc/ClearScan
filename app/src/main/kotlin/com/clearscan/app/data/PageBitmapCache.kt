package com.clearscan.app.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max

/**
 * Memory-safe, version-keyed local bitmap cache so thumbnails and full-page scans
 * scroll at 60fps and refresh immediately whenever a page is re-cropped or re-filtered.
 */
object PageBitmapCache {
    private val maxMemoryKb = (Runtime.getRuntime().maxMemory() / 1024L).toInt()
    private val cacheSizeKb = (maxMemoryKb / 6).coerceIn(8 * 1024, 64 * 1024)

    private val cache = object : LruCache<String, Bitmap>(cacheSizeKb) {
        override fun sizeOf(key: String, value: Bitmap): Int =
            max(1, value.byteCount / 1024)
    }

    fun getCached(path: String, version: Long, maxDim: Int): Bitmap? {
        return cache.get(cacheKey(path, version, maxDim))
    }

    suspend fun loadBitmap(path: String, version: Long, maxDim: Int): Bitmap? {
        val key = cacheKey(path, version, maxDim)
        cache.get(key)?.let { if (!it.isRecycled) return it }

        return withContext(Dispatchers.IO) {
            val file = File(path)
            if (!file.exists()) return@withContext null
            val decoded = decodeSampledBitmap(file, maxDim) ?: return@withContext null
            cache.put(key, decoded)
            decoded
        }
    }

    fun invalidatePath(path: String) {
        val snapshot = cache.snapshot()
        snapshot.keys.filter { it.startsWith("$path|") }.forEach { cache.remove(it) }
    }

    fun clear() {
        cache.evictAll()
    }

    private fun cacheKey(path: String, version: Long, maxDim: Int): String = "$path|$version|$maxDim"

    private fun decodeSampledBitmap(file: File, maxDim: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        val rawW = bounds.outWidth
        val rawH = bounds.outHeight
        if (rawW <= 0 || rawH <= 0) return null

        var sample = 1
        while (max(rawW / sample, rawH / sample) > maxDim * 2) {
            sample *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return BitmapFactory.decodeFile(file.absolutePath, decodeOpts)
    }
}
