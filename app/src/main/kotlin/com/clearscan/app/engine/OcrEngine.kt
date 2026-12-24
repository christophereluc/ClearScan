package com.clearscan.app.engine

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * 100% on-device OCR using the bundled ML Kit Latin model (no network connection required).
 */
class OcrEngine {
    private val recognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    suspend fun extractTextFromFile(imageFile: File): String = withContext(Dispatchers.Default) {
        val bitmap = ImageProcessor.decodeSampled(imageFile, 1800)
            ?: return@withContext ""
        try {
            extractTextFromBitmap(bitmap)
        } finally {
            bitmap.recycle()
        }
    }

    suspend fun extractTextFromBitmap(bitmap: Bitmap): String = suspendCancellableCoroutine { cont ->
        val inputImage = InputImage.fromBitmap(bitmap, 0)
        recognizer.process(inputImage)
            .addOnSuccessListener { visionText ->
                if (cont.isActive) {
                    val formatted = visionText.textBlocks
                        .joinToString("\n\n") { block -> block.text.trim() }
                        .trim()
                    cont.resume(formatted)
                }
            }
            .addOnFailureListener { error ->
                if (cont.isActive) {
                    cont.resumeWithException(error)
                }
            }
    }
}
