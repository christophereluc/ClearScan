package com.clearscan.app.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import com.clearscan.app.data.PointNorm
import com.clearscan.app.data.QuadPoints
import com.clearscan.app.data.ScanFilter
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

object ImageProcessor {

    const val MAX_SAVED_DIMENSION = 2048
    const val MAX_PREVIEW_DIMENSION = 1000
    const val THUMBNAIL_DIMENSION = 420

    /**
     * Imports a photo from a Content Uri, applies EXIF orientation, caps resolution to prevent OOM,
     * and writes a clean upright JPEG to [destinationFile].
     */
    fun importUriToFile(context: Context, uri: Uri, destinationFile: File): Boolean {
        return try {
            val orientation = context.contentResolver.openInputStream(uri)?.use { stream ->
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL,
                )
            } ?: ExifInterface.ORIENTATION_NORMAL

            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, bounds)
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return false

            var sample = 1
            while (max(bounds.outWidth / sample, bounds.outHeight / sample) > MAX_SAVED_DIMENSION * 2) {
                sample *= 2
            }

            val decoded = context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(
                    stream,
                    null,
                    BitmapFactory.Options().apply {
                        inSampleSize = sample
                        inPreferredConfig = Bitmap.Config.ARGB_8888
                    },
                )
            } ?: return false

            val oriented = applyExifOrientation(decoded, orientation)
            if (oriented !== decoded) decoded.recycle()

            val scaled = scaleDownIfNeeded(oriented, MAX_SAVED_DIMENSION)
            if (scaled !== oriented) oriented.recycle()

            destinationFile.parentFile?.mkdirs()
            FileOutputStream(destinationFile).use { out ->
                scaled.compress(Bitmap.CompressFormat.JPEG, 93, out)
            }
            scaled.recycle()
            true
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Normalizes EXIF rotation in-place for a freshly captured CameraX JPEG file.
     */
    fun normalizeCapturedFileInPlace(file: File): Boolean {
        return try {
            val exif = ExifInterface(file.absolutePath)
            val orientation = exif.getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL,
            )
            val bitmap = decodeSampled(file, MAX_SAVED_DIMENSION) ?: return false
            val oriented = applyExifOrientation(bitmap, orientation)
            if (oriented !== bitmap) bitmap.recycle()
            val scaled = scaleDownIfNeeded(oriented, MAX_SAVED_DIMENSION)
            if (scaled !== oriented) oriented.recycle()

            FileOutputStream(file).use { out ->
                scaled.compress(Bitmap.CompressFormat.JPEG, 93, out)
            }
            scaled.recycle()
            true
        } catch (_: Exception) {
            false
        }
    }

    fun decodeSampled(file: File, maxDim: Int): Bitmap? {
        if (!file.exists()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sample = 1
        while (max(bounds.outWidth / sample, bounds.outHeight / sample) > maxDim * 2) {
            sample *= 2
        }
        val decoded = BitmapFactory.decodeFile(
            file.absolutePath,
            BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            },
        ) ?: return null

        val scaled = scaleDownIfNeeded(decoded, maxDim)
        if (scaled !== decoded) decoded.recycle()
        return scaled
    }

    fun rotateBitmap(source: Bitmap, degrees: Int): Bitmap {
        val normalized = ((degrees % 360) + 360) % 360
        if (normalized == 0) return source
        val matrix = Matrix().apply { postRotate(normalized.toFloat()) }
        return Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
    }

    fun rotateQuad90Cw(quad: QuadPoints): QuadPoints {
        fun rot(p: PointNorm) = PointNorm(1f - p.y, p.x).coerced()
        // After 90 deg CW rotation: old BL becomes TL, old TL becomes TR, old TR becomes BR, old BR becomes BL
        return QuadPoints(
            topLeft = rot(quad.bottomLeft),
            topRight = rot(quad.topLeft),
            bottomRight = rot(quad.topRight),
            bottomLeft = rot(quad.bottomRight),
        )
    }

    fun rotateQuad90Ccw(quad: QuadPoints): QuadPoints {
        fun rot(p: PointNorm) = PointNorm(p.y, 1f - p.x).coerced()
        // After 90 deg CCW rotation: old TR becomes TL, old BR becomes TR, old BL becomes BR, old TL becomes BL
        return QuadPoints(
            topLeft = rot(quad.topRight),
            topRight = rot(quad.bottomRight),
            bottomRight = rot(quad.bottomLeft),
            bottomLeft = rot(quad.topLeft),
        )
    }

    /**
     * Checks that the 4 corners form a non-degenerate convex quadrilateral in clockwise order.
     */
    fun isValidConvexQuad(quad: QuadPoints): Boolean {
        val pts = quad.asList()
        var positive = 0
        var negative = 0
        for (i in 0 until 4) {
            val a = pts[i]
            val b = pts[(i + 1) % 4]
            val c = pts[(i + 2) % 4]
            val cross = (b.x - a.x) * (c.y - b.y) - (b.y - a.y) * (c.x - b.x)
            if (abs(cross) < 0.0005f) return false
            if (cross > 0f) positive++ else negative++
        }
        val area = computeQuadArea(quad)
        return (positive == 4 || negative == 4) && area >= 0.02f
    }

    fun computeQuadArea(quad: QuadPoints): Float {
        val p = quad.asList()
        var sum = 0f
        for (i in 0 until 4) {
            val j = (i + 1) % 4
            sum += p[i].x * p[j].y - p[j].x * p[i].y
        }
        return abs(sum) * 0.5f
    }

    /**
     * Fast on-device automatic document boundary detector.
     * Downsamples the image, computes luminance + Sobel gradient magnitude, and looks for a bright
     * paper region / strong outer rectangular edge envelope. Falls back cleanly to a subtle inset quad.
     */
    fun detectDocumentCorners(source: Bitmap): QuadPoints {
        val analysis = scaleDownIfNeeded(source, 240)
        val w = analysis.width
        val h = analysis.height
        if (w < 32 || h < 32) {
            if (analysis !== source) analysis.recycle()
            return QuadPoints.DEFAULT_INSET
        }

        val pixels = IntArray(w * h)
        analysis.getPixels(pixels, 0, w, 0, 0, w, h)
        if (analysis !== source) analysis.recycle()

        val gray = IntArray(w * h)
        var sumLum = 0L
        for (i in pixels.indices) {
            val c = pixels[i]
            val lum = (Color.red(c) * 77 + Color.green(c) * 150 + Color.blue(c) * 29) shr 8
            gray[i] = lum
            sumLum += lum
        }
        val meanLum = (sumLum / pixels.size).toInt()

        // Compute Sobel gradient magnitude
        val grad = IntArray(w * h)
        var maxGrad = 1
        for (y in 1 until h - 1) {
            val row = y * w
            for (x in 1 until w - 1) {
                val tl = gray[row - w + x - 1]
                val t = gray[row - w + x]
                val tr = gray[row - w + x + 1]
                val l = gray[row + x - 1]
                val r = gray[row + x + 1]
                val bl = gray[row + w + x - 1]
                val b = gray[row + w + x]
                val br = gray[row + w + x + 1]
                val gx = -tl + tr - 2 * l + 2 * r - bl + br
                val gy = -tl - 2 * t - tr + bl + 2 * b + br
                val mag = abs(gx) + abs(gy)
                grad[row + x] = mag
                if (mag > maxGrad) maxGrad = mag
            }
        }

        val edgeThreshold = max(80, (maxGrad * 0.20f).toInt())
        val marginX = max(2, (w * 0.03f).toInt())
        val marginY = max(2, (h * 0.03f).toInt())

        // Collect strong edge / paper-boundary points excluding extreme 3% border noise
        var bestTL = PointNorm(0.08f, 0.08f)
        var bestTR = PointNorm(0.92f, 0.08f)
        var bestBR = PointNorm(0.92f, 0.92f)
        var bestBL = PointNorm(0.08f, 0.92f)

        var minSum = Int.MAX_VALUE
        var maxSum = Int.MIN_VALUE
        var minDiff = Int.MAX_VALUE
        var maxDiff = Int.MIN_VALUE
        var candidateCount = 0

        val brightThreshold = (meanLum + 18).coerceAtMost(210)
        for (y in marginY until h - marginY) {
            val row = y * w
            for (x in marginX until w - marginX) {
                val isStrongEdge = grad[row + x] >= edgeThreshold
                val isBrightPaper = gray[row + x] >= brightThreshold && grad[row + x] >= edgeThreshold / 2
                if (isStrongEdge || isBrightPaper) {
                    candidateCount++
                    val sum = x + y
                    val diff = x - y
                    if (sum < minSum) {
                        minSum = sum
                        bestTL = PointNorm(x.toFloat() / w, y.toFloat() / h)
                    }
                    if (sum > maxSum) {
                        maxSum = sum
                        bestBR = PointNorm(x.toFloat() / w, y.toFloat() / h)
                    }
                    if (diff > maxDiff) {
                        maxDiff = diff
                        bestTR = PointNorm(x.toFloat() / w, y.toFloat() / h)
                    }
                    if (diff < minDiff) {
                        minDiff = diff
                        bestBL = PointNorm(x.toFloat() / w, y.toFloat() / h)
                    }
                }
            }
        }

        if (candidateCount < 40) return QuadPoints.DEFAULT_INSET

        val detected = QuadPoints(bestTL, bestTR, bestBR, bestBL)
        val area = computeQuadArea(detected)
        return if (isValidConvexQuad(detected) && area in 0.18f..0.96f) {
            detected
        } else {
            QuadPoints.DEFAULT_INSET
        }
    }

    /**
     * Performs full pipeline: rotate raw image -> perspective warp -> document enhancement filter.
     */
    fun renderProcessedPage(
        rawFile: File,
        corners: QuadPoints,
        rotationDegrees: Int,
        filter: ScanFilter,
        brightness: Float,
        contrast: Float,
        maxDimension: Int = MAX_SAVED_DIMENSION,
    ): Bitmap? {
        val raw = decodeSampled(rawFile, maxDimension) ?: return null
        val rotated = rotateBitmap(raw, rotationDegrees)
        if (rotated !== raw) raw.recycle()

        val warped = warpPerspective(rotated, corners, maxDimension)
        if (warped !== rotated) rotated.recycle()

        val filtered = applyFilter(warped, filter, brightness, contrast)
        if (filtered !== warped) warped.recycle()
        return filtered
    }

    /**
     * Warps an arbitrary 4-corner quadrilateral onto a true-aspect-ratio upright rectangle
     * using Android's native homography (Matrix.setPolyToPoly).
     */
    fun warpPerspective(source: Bitmap, corners: QuadPoints, maxOutputDim: Int = MAX_SAVED_DIMENSION): Bitmap {
        val w = source.width.toFloat()
        val h = source.height.toFloat()

        val safeQuad = if (isValidConvexQuad(corners)) corners else QuadPoints.FULL

        val tlX = safeQuad.topLeft.x * w
        val tlY = safeQuad.topLeft.y * h
        val trX = safeQuad.topRight.x * w
        val trY = safeQuad.topRight.y * h
        val brX = safeQuad.bottomRight.x * w
        val brY = safeQuad.bottomRight.y * h
        val blX = safeQuad.bottomLeft.x * w
        val blY = safeQuad.bottomLeft.y * h

        val topWidth = hypot(trX - tlX, trY - tlY)
        val bottomWidth = hypot(brX - blX, brY - blY)
        val leftHeight = hypot(blX - tlX, blY - tlY)
        val rightHeight = hypot(brX - trX, brY - trY)

        var outW = max(topWidth, bottomWidth).roundToInt().coerceAtLeast(64)
        var outH = max(leftHeight, rightHeight).roundToInt().coerceAtLeast(64)

        val maxSide = max(outW, outH)
        if (maxSide > maxOutputDim) {
            val scale = maxOutputDim.toFloat() / maxSide.toFloat()
            outW = (outW * scale).roundToInt().coerceAtLeast(64)
            outH = (outH * scale).roundToInt().coerceAtLeast(64)
        }

        val src = floatArrayOf(tlX, tlY, trX, trY, brX, brY, blX, blY)
        val dst = floatArrayOf(
            0f, 0f,
            outW.toFloat(), 0f,
            outW.toFloat(), outH.toFloat(),
            0f, outH.toFloat(),
        )

        val matrix = Matrix()
        val ok = matrix.setPolyToPoly(src, 0, dst, 0, 4)
        if (!ok) {
            return scaleDownIfNeeded(source, maxOutputDim)
        }

        val output = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        canvas.drawColor(Color.WHITE)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(source, matrix, paint)
        return output
    }

    /**
     * Applies on-device document enhancement filters + user brightness/contrast fine-tuning.
     */
    fun applyFilter(
        source: Bitmap,
        filter: ScanFilter,
        brightness: Float = 0f,
        contrast: Float = 1f,
    ): Bitmap {
        val filtered = when (filter) {
            ScanFilter.ORIGINAL -> source.copy(Bitmap.Config.ARGB_8888, true)
            ScanFilter.MAGIC_COLOR -> applyMagicColor(source)
            ScanFilter.BLACK_AND_WHITE -> applyAdaptiveBlackAndWhite(source)
            ScanFilter.GRAYSCALE -> applyCleanGrayscale(source)
            ScanFilter.LIGHTEN -> applyLighten(source)
        }

        val needsAdjustment = abs(brightness) > 0.005f || abs(contrast - 1f) > 0.005f
        if (!needsAdjustment) return filtered

        val adjusted = applyBrightnessContrast(filtered, brightness, contrast)
        filtered.recycle()
        return adjusted
    }

    /**
     * Magic Color: Uses an O(W*H) integral-image local illumination estimate to flatten uneven
     * paper shadows to crisp white while preserving rich ink, highlighters, and color stamps.
     */
    private fun applyMagicColor(source: Bitmap): Bitmap {
        val w = source.width
        val h = source.height
        val pixels = IntArray(w * h)
        source.getPixels(pixels, 0, w, 0, 0, w, h)

        val lum = IntArray(w * h)
        for (i in pixels.indices) {
            val c = pixels[i]
            lum[i] = (Color.red(c) * 77 + Color.green(c) * 150 + Color.blue(c) * 29) shr 8
        }

        val integral = buildIntegralImage(lum, w, h)
        val radius = max(14, min(w, h) / 14)

        val out = IntArray(w * h)
        for (y in 0 until h) {
            val y0 = max(0, y - radius)
            val y1 = min(h - 1, y + radius)
            val row = y * w
            for (x in 0 until w) {
                val x0 = max(0, x - radius)
                val x1 = min(w - 1, x + radius)
                val localMean = queryIntegralMean(integral, w, x0, y0, x1, y1)
                // Estimate local paper white slightly above local mean
                val paperEst = (localMean * 1.12f).coerceIn(115f, 255f)
                val gain = 255f / paperEst

                val c = pixels[row + x]
                var r = (Color.red(c) * gain)
                var g = (Color.green(c) * gain)
                var b = (Color.blue(c) * gain)

                // Mild contrast & saturation pop for crisp ink on pure white paper
                r = ((r - 128f) * 1.28f + 134f).coerceIn(0f, 255f)
                g = ((g - 128f) * 1.28f + 134f).coerceIn(0f, 255f)
                b = ((b - 128f) * 1.28f + 134f).coerceIn(0f, 255f)

                val gray = 0.299f * r + 0.587f * g + 0.114f * b
                val sat = 1.22f
                val nr = (gray + (r - gray) * sat).roundToInt().coerceIn(0, 255)
                val ng = (gray + (g - gray) * sat).roundToInt().coerceIn(0, 255)
                val nb = (gray + (b - gray) * sat).roundToInt().coerceIn(0, 255)

                out[row + x] = Color.rgb(nr, ng, nb)
            }
        }

        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }

    /**
     * Adaptive local B&W thresholding (Bradley integral image method with soft ink edge smoothing).
     * Eliminates shadows across folded receipts and book spines while keeping tiny text razor sharp.
     */
    private fun applyAdaptiveBlackAndWhite(source: Bitmap): Bitmap {
        val w = source.width
        val h = source.height
        val pixels = IntArray(w * h)
        source.getPixels(pixels, 0, w, 0, 0, w, h)

        val lum = IntArray(w * h)
        for (i in pixels.indices) {
            val c = pixels[i]
            lum[i] = (Color.red(c) * 77 + Color.green(c) * 150 + Color.blue(c) * 29) shr 8
        }

        val integral = buildIntegralImage(lum, w, h)
        val radius = max(12, min(w, h) / 18)

        val out = IntArray(w * h)
        for (y in 0 until h) {
            val y0 = max(0, y - radius)
            val y1 = min(h - 1, y + radius)
            val row = y * w
            for (x in 0 until w) {
                val x0 = max(0, x - radius)
                val x1 = min(w - 1, x + radius)
                val localMean = queryIntegralMean(integral, w, x0, y0, x1, y1)
                val v = lum[row + x].toFloat()
                val threshold = localMean * 0.88f

                // Soft ramp over a narrow band around threshold so letter curves stay anti-aliased
                val mapped = when {
                    v < threshold - 12f -> 18
                    v > threshold + 6f -> 255
                    else -> {
                        val t = (v - (threshold - 12f)) / 18f
                        (18f + t * 237f).roundToInt().coerceIn(18, 255)
                    }
                }
                out[row + x] = Color.rgb(mapped, mapped, mapped)
            }
        }
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun applyCleanGrayscale(source: Bitmap): Bitmap {
        val w = source.width
        val h = source.height
        val pixels = IntArray(w * h)
        source.getPixels(pixels, 0, w, 0, 0, w, h)

        val lum = IntArray(w * h)
        for (i in pixels.indices) {
            val c = pixels[i]
            lum[i] = (Color.red(c) * 77 + Color.green(c) * 150 + Color.blue(c) * 29) shr 8
        }

        val integral = buildIntegralImage(lum, w, h)
        val radius = max(14, min(w, h) / 14)

        val out = IntArray(w * h)
        for (y in 0 until h) {
            val y0 = max(0, y - radius)
            val y1 = min(h - 1, y + radius)
            val row = y * w
            for (x in 0 until w) {
                val x0 = max(0, x - radius)
                val x1 = min(w - 1, x + radius)
                val localMean = queryIntegralMean(integral, w, x0, y0, x1, y1)
                val paperEst = (localMean * 1.10f).coerceIn(115f, 255f)
                val normalized = (lum[row + x] * 255f / paperEst)
                val contrasted = ((normalized - 128f) * 1.25f + 132f).roundToInt().coerceIn(0, 255)
                out[row + x] = Color.rgb(contrasted, contrasted, contrasted)
            }
        }
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun applyLighten(source: Bitmap): Bitmap {
        val w = source.width
        val h = source.height
        val pixels = IntArray(w * h)
        source.getPixels(pixels, 0, w, 0, 0, w, h)

        // Precompute gamma LUT for fast execution
        val lut = IntArray(256) { i ->
            val norm = i / 255.0
            val lifted = norm.pow(0.72) * 255.0
            ((lifted - 128.0) * 1.08 + 135.0).roundToInt().coerceIn(0, 255)
        }

        val out = IntArray(w * h)
        for (i in pixels.indices) {
            val c = pixels[i]
            out[i] = Color.rgb(lut[Color.red(c)], lut[Color.green(c)], lut[Color.blue(c)])
        }
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun applyBrightnessContrast(source: Bitmap, brightness: Float, contrast: Float): Bitmap {
        val output = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val translate = (-0.5f * contrast + 0.5f + brightness) * 255f
        val cm = ColorMatrix(
            floatArrayOf(
                contrast, 0f, 0f, 0f, translate,
                0f, contrast, 0f, 0f, translate,
                0f, 0f, contrast, 0f, translate,
                0f, 0f, 0f, 1f, 0f,
            ),
        )
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(cm)
        }
        canvas.drawBitmap(source, 0f, 0f, paint)
        return output
    }

    fun createThumbnail(source: Bitmap, maxDim: Int = THUMBNAIL_DIMENSION): Bitmap {
        return scaleDownIfNeeded(source, maxDim, copyAlways = true)
    }

    private fun buildIntegralImage(lum: IntArray, w: Int, h: Int): LongArray {
        val stride = w + 1
        val integral = LongArray((w + 1) * (h + 1))
        for (y in 1..h) {
            var rowSum = 0L
            val srcRow = (y - 1) * w
            val dstRow = y * stride
            val prevRow = (y - 1) * stride
            for (x in 1..w) {
                rowSum += lum[srcRow + x - 1]
                integral[dstRow + x] = integral[prevRow + x] + rowSum
            }
        }
        return integral
    }

    private fun queryIntegralMean(integral: LongArray, w: Int, x0: Int, y0: Int, x1: Int, y1: Int): Float {
        val stride = w + 1
        val a = integral[y0 * stride + x0]
        val b = integral[y0 * stride + (x1 + 1)]
        val c = integral[(y1 + 1) * stride + x0]
        val d = integral[(y1 + 1) * stride + (x1 + 1)]
        val count = ((x1 - x0 + 1) * (y1 - y0 + 1)).coerceAtLeast(1)
        return (d - b - c + a).toFloat() / count.toFloat()
    }

    private fun scaleDownIfNeeded(source: Bitmap, maxDim: Int, copyAlways: Boolean = false): Bitmap {
        val maxSide = max(source.width, source.height)
        if (maxSide <= maxDim) {
            return if (copyAlways) source.copy(Bitmap.Config.ARGB_8888, false) else source
        }
        val scale = maxDim.toFloat() / maxSide.toFloat()
        val nw = (source.width * scale).roundToInt().coerceAtLeast(1)
        val nh = (source.height * scale).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(source, nw, nh, true)
    }

    private fun applyExifOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.preScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.preScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.preScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.preScale(-1f, 1f)
            }
            else -> return bitmap
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }
}
