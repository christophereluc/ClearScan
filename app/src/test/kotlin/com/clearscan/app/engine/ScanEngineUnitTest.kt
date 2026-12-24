package com.clearscan.app.engine

import com.clearscan.app.data.ExportPageSize
import com.clearscan.app.data.PointNorm
import com.clearscan.app.data.QuadPoints
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScanEngineUnitTest {

    @Test
    fun quadPointsEncodeDecodeRoundTrip() {
        val original = QuadPoints(
            topLeft = PointNorm(0.12f, 0.15f),
            topRight = PointNorm(0.88f, 0.10f),
            bottomRight = PointNorm(0.91f, 0.92f),
            bottomLeft = PointNorm(0.09f, 0.89f),
        )
        val decoded = QuadPoints.decode(original.encode())
        assertEquals(original.topLeft.x, decoded.topLeft.x, 1e-5f)
        assertEquals(original.topLeft.y, decoded.topLeft.y, 1e-5f)
        assertEquals(original.bottomRight.x, decoded.bottomRight.x, 1e-5f)
        assertEquals(original.bottomRight.y, decoded.bottomRight.y, 1e-5f)
    }

    @Test
    fun quadConvexityRejectsBowtieAndTinyArea() {
        assertTrue(ImageProcessor.isValidConvexQuad(QuadPoints.FULL))
        assertTrue(ImageProcessor.isValidConvexQuad(QuadPoints.DEFAULT_INSET))

        // Self-intersecting bowtie quad
        val bowtie = QuadPoints(
            topLeft = PointNorm(0.1f, 0.1f),
            topRight = PointNorm(0.9f, 0.9f),
            bottomRight = PointNorm(0.9f, 0.1f),
            bottomLeft = PointNorm(0.1f, 0.9f),
        )
        assertFalse(ImageProcessor.isValidConvexQuad(bowtie))

        // Too-tiny quad (< 2% area)
        val tiny = QuadPoints(
            topLeft = PointNorm(0.45f, 0.45f),
            topRight = PointNorm(0.50f, 0.45f),
            bottomRight = PointNorm(0.50f, 0.50f),
            bottomLeft = PointNorm(0.45f, 0.50f),
        )
        assertFalse(ImageProcessor.isValidConvexQuad(tiny))
    }

    @Test
    fun quadRotationFourTimesReturnsOriginal() {
        val start = QuadPoints(
            topLeft = PointNorm(0.15f, 0.20f),
            topRight = PointNorm(0.85f, 0.18f),
            bottomRight = PointNorm(0.82f, 0.88f),
            bottomLeft = PointNorm(0.10f, 0.84f),
        )
        var q = start
        repeat(4) { q = ImageProcessor.rotateQuad90Cw(q) }
        assertEquals(start.topLeft.x, q.topLeft.x, 1e-4f)
        assertEquals(start.topLeft.y, q.topLeft.y, 1e-4f)
        assertEquals(start.bottomRight.x, q.bottomRight.x, 1e-4f)
        assertEquals(start.bottomRight.y, q.bottomRight.y, 1e-4f)

        val roundTrip = ImageProcessor.rotateQuad90Ccw(ImageProcessor.rotateQuad90Cw(start))
        assertEquals(start.topRight.x, roundTrip.topRight.x, 1e-4f)
        assertEquals(start.topRight.y, roundTrip.topRight.y, 1e-4f)
    }

    @Test
    fun pdfPageSizingHandlesPortraitAndLandscape() {
        val (a4PortW, a4PortH) = PdfExporter.computePdfPageSize(1000, 1400, ExportPageSize.A4)
        assertEquals(595, a4PortW)
        assertEquals(842, a4PortH)

        val (a4LandW, a4LandH) = PdfExporter.computePdfPageSize(1400, 1000, ExportPageSize.A4)
        assertEquals(842, a4LandW)
        assertEquals(595, a4LandH)

        val (autoW, autoH) = PdfExporter.computePdfPageSize(1000, 2000, ExportPageSize.AUTO_FIT)
        assertEquals(595, autoW)
        assertEquals(1190, autoH)
    }
}
