package com.clearscan.app.data

import kotlinx.serialization.Serializable

@Serializable
enum class ScanFilter(val label: String, val shortDescription: String) {
    MAGIC_COLOR("Magic Color", "Crisp white paper, vivid ink"),
    BLACK_AND_WHITE("Doc B&W", "Sharp monochrome for receipts & forms"),
    GRAYSCALE("Grayscale", "Clean archival gray tones"),
    LIGHTEN("Lighten", "Lifts dim lighting & shadows"),
    ORIGINAL("Original", "Perspective-corrected natural color"),
}

@Serializable
enum class ExportPageSize(val label: String, val subtitle: String, val widthPt: Int?, val heightPt: Int?) {
    AUTO_FIT("Auto Fit", "Matches each page's aspect ratio", null, null),
    A4("A4", "210 × 297 mm", 595, 842),
    US_LETTER("US Letter", "8.5 × 11 in", 612, 792),
}

@Serializable
enum class ExportQuality(val label: String, val subtitle: String, val maxDimensionPx: Int, val jpegQuality: Int) {
    HIGH("Original", "Crisp print quality", 2400, 92),
    BALANCED("Balanced", "Sharp & moderate size", 1600, 82),
    COMPACT("Compact", "Small file for email", 1100, 68),
}

enum class SortOrder(val label: String) {
    NEWEST("Newest first"),
    OLDEST("Oldest first"),
    NAME_ASC("Name (A–Z)"),
    PAGES_DESC("Most pages"),
}

@Serializable
data class PointNorm(val x: Float, val y: Float) {
    fun coerced(): PointNorm = PointNorm(x.coerceIn(0f, 1f), y.coerceIn(0f, 1f))
}

@Serializable
data class QuadPoints(
    val topLeft: PointNorm,
    val topRight: PointNorm,
    val bottomRight: PointNorm,
    val bottomLeft: PointNorm,
) {
    fun asList(): List<PointNorm> = listOf(topLeft, topRight, bottomRight, bottomLeft)

    fun encode(): String =
        "${topLeft.x},${topLeft.y};${topRight.x},${topRight.y};${bottomRight.x},${bottomRight.y};${bottomLeft.x},${bottomLeft.y}"

    companion object {
        val FULL = QuadPoints(
            topLeft = PointNorm(0f, 0f),
            topRight = PointNorm(1f, 0f),
            bottomRight = PointNorm(1f, 1f),
            bottomLeft = PointNorm(0f, 1f),
        )

        val DEFAULT_INSET = QuadPoints(
            topLeft = PointNorm(0.08f, 0.08f),
            topRight = PointNorm(0.92f, 0.08f),
            bottomRight = PointNorm(0.92f, 0.92f),
            bottomLeft = PointNorm(0.08f, 0.92f),
        )

        fun decode(encoded: String): QuadPoints {
            val parts = encoded.split(";")
            if (parts.size != 4) return FULL
            val pts = parts.mapNotNull { part ->
                val xy = part.split(",")
                if (xy.size != 2) return@mapNotNull null
                val x = xy[0].toFloatOrNull() ?: return@mapNotNull null
                val y = xy[1].toFloatOrNull() ?: return@mapNotNull null
                PointNorm(x, y).coerced()
            }
            if (pts.size != 4) return FULL
            return QuadPoints(pts[0], pts[1], pts[2], pts[3])
        }

        fun fromList(list: List<PointNorm>): QuadPoints {
            require(list.size == 4)
            return QuadPoints(list[0].coerced(), list[1].coerced(), list[2].coerced(), list[3].coerced())
        }
    }
}

data class ScanFolder(
    val id: String,
    val name: String,
    val colorHex: Long,
    val createdAt: Long,
)

data class ScanPage(
    val id: String,
    val documentId: String,
    val pageIndex: Int,
    val rawImagePath: String,
    val processedImagePath: String,
    val thumbnailPath: String,
    val corners: QuadPoints = QuadPoints.FULL,
    val rotationDegrees: Int = 0,
    val filter: ScanFilter = ScanFilter.MAGIC_COLOR,
    val brightness: Float = 0f,
    val contrast: Float = 1f,
    val ocrText: String = "",
    val updatedAt: Long = System.currentTimeMillis(),
)

data class ScanDocument(
    val id: String,
    val title: String,
    val folderId: String?,
    val createdAt: Long,
    val updatedAt: Long,
    val pages: List<ScanPage>,
) {
    val pageCount: Int get() = pages.size
    val coverThumbnailPath: String? get() = pages.firstOrNull()?.thumbnailPath
    val coverUpdatedAt: Long get() = pages.firstOrNull()?.updatedAt ?: updatedAt
    val hasOcrText: Boolean get() = pages.any { it.ocrText.isNotBlank() }
    val combinedOcrText: String get() = pages.joinToString("\n\n") { it.ocrText.trim() }.trim()
}

data class PdfExportOptions(
    val pageSize: ExportPageSize = ExportPageSize.AUTO_FIT,
    val quality: ExportQuality = ExportQuality.BALANCED,
    val fileName: String = "ClearScan_Document",
)

data class PendingCaptureItem(
    val tempId: String,
    val rawFilePath: String,
    val corners: QuadPoints,
    val rotationDegrees: Int = 0,
    val filter: ScanFilter = ScanFilter.MAGIC_COLOR,
    val brightness: Float = 0f,
    val contrast: Float = 1f,
)
