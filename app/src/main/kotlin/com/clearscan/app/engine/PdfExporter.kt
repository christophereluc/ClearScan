package com.clearscan.app.engine

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import com.clearscan.app.data.ExportPageSize
import com.clearscan.app.data.PdfExportOptions
import com.clearscan.app.data.ScanPage
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Generates clean, 100% watermark-free multi-page PDFs entirely on-device.
 */
object PdfExporter {

    fun exportToFile(pages: List<ScanPage>, options: PdfExportOptions, outputFile: File): Long {
        outputFile.parentFile?.mkdirs()
        FileOutputStream(outputFile).use { stream ->
            exportToStream(pages, options, stream)
        }
        return outputFile.length()
    }

    fun exportToStream(pages: List<ScanPage>, options: PdfExportOptions, outputStream: OutputStream) {
        val pdfDocument = PdfDocument()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        try {
            pages.forEachIndexed { index, scanPage ->
                val rawBitmap = ImageProcessor.decodeSampled(
                    File(scanPage.processedImagePath),
                    options.quality.maxDimensionPx,
                ) ?: return@forEachIndexed

                // Re-compress to JPEG quality setting so Compact/Balanced PDFs stay email-friendly
                val compressedBitmap = compressForPdf(rawBitmap, options.quality.jpegQuality)
                if (compressedBitmap !== rawBitmap) rawBitmap.recycle()

                val (pageW, pageH) = computePdfPageSize(
                    bitmapW = compressedBitmap.width,
                    bitmapH = compressedBitmap.height,
                    pageSize = options.pageSize,
                )

                val pageInfo = PdfDocument.PageInfo.Builder(pageW, pageH, index + 1).create()
                val pdfPage = pdfDocument.startPage(pageInfo)
                val canvas = pdfPage.canvas
                canvas.drawColor(Color.WHITE)

                val destRect = computeFitRect(
                    srcW = compressedBitmap.width.toFloat(),
                    srcH = compressedBitmap.height.toFloat(),
                    dstW = pageW.toFloat(),
                    dstH = pageH.toFloat(),
                    margin = if (options.pageSize == ExportPageSize.AUTO_FIT) 0f else 18f,
                )

                canvas.drawBitmap(compressedBitmap, null, destRect, paint)
                pdfDocument.finishPage(pdfPage)
                compressedBitmap.recycle()
            }

            pdfDocument.writeTo(outputStream)
            outputStream.flush()
        } finally {
            pdfDocument.close()
        }
    }

    internal fun computePdfPageSize(bitmapW: Int, bitmapH: Int, pageSize: ExportPageSize): Pair<Int, Int> {
        val fixedW = pageSize.widthPt
        val fixedH = pageSize.heightPt
        if (fixedW != null && fixedH != null) {
            // Auto-orient landscape scans onto landscape A4/Letter pages
            return if (bitmapW > bitmapH) fixedH to fixedW else fixedW to fixedH
        }
        // Auto-fit: target 595pt width (standard A4 width) and exact aspect ratio
        val targetW = 595
        val aspect = bitmapH.toFloat() / bitmapW.coerceAtLeast(1).toFloat()
        val targetH = (targetW * aspect).roundToInt().coerceIn(200, 1400)
        return targetW to targetH
    }

    internal fun computeFitRect(srcW: Float, srcH: Float, dstW: Float, dstH: Float, margin: Float): RectF {
        val availW = (dstW - margin * 2f).coerceAtLeast(1f)
        val availH = (dstH - margin * 2f).coerceAtLeast(1f)
        val scale = min(availW / srcW.coerceAtLeast(1f), availH / srcH.coerceAtLeast(1f))
        val drawW = srcW * scale
        val drawH = srcH * scale
        val left = (dstW - drawW) / 2f
        val top = (dstH - drawH) / 2f
        return RectF(left, top, left + drawW, top + drawH)
    }

    private fun compressForPdf(bitmap: Bitmap, jpegQuality: Int): Bitmap {
        if (jpegQuality >= 95) return bitmap
        val baos = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, jpegQuality, baos)
        val bytes = baos.toByteArray()
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: bitmap
    }
}
