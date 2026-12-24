package com.clearscan.app.ui.editor

import android.app.Activity
import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.RotateLeft
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.CropFree
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.clearscan.app.data.DocumentRepository
import com.clearscan.app.data.PointNorm
import com.clearscan.app.data.QuadPoints
import com.clearscan.app.data.ScanFilter
import com.clearscan.app.engine.ImageProcessor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt

private enum class EditorStep { CROP, ENHANCE }

/**
 * Interactive 4-corner perspective cropper (with live magnifying loupe) + Document Enhancement Studio.
 * Handles both:
 *  - Staging/reviewing newly captured or imported pages (when [existingPageId] == null)
 *  - Non-destructively re-editing any previously saved page (when [existingPageId] != null)
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CropEnhanceScreen(
    repository: DocumentRepository,
    existingPageId: String?,
    onCancel: () -> Unit,
    onSavedDocument: (documentId: String) -> Unit,
    onSavedExistingPage: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val pendingCaptures by repository.pendingCaptures.collectAsState()
    val existingPage = remember(existingPageId) {
        existingPageId?.let { repository.findPageById(it) }
    }

    var currentIndex by remember { mutableIntStateOf(0) }
    var step by remember { mutableStateOf(if (existingPageId != null) EditorStep.ENHANCE else EditorStep.CROP) }
    var showAdjustSliders by remember { mutableStateOf(false) }
    var isSaving by remember { mutableStateOf(false) }
    var hasCommitted by remember { mutableStateOf(false) }

    // Keep status bar icons light against the dark editor canvas
    val view = LocalView.current
    DisposableEffect(view) {
        val window = (view.context as? Activity)?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        val previousLight = controller?.isAppearanceLightStatusBars ?: true
        controller?.isAppearanceLightStatusBars = false
        onDispose {
            controller?.isAppearanceLightStatusBars = previousLight
        }
    }

    // Active editing state for whichever page is currently selected
    val activePending = if (existingPage == null && pendingCaptures.isNotEmpty()) {
        pendingCaptures[currentIndex.coerceIn(0, pendingCaptures.lastIndex)]
    } else {
        null
    }

    val rawPath = existingPage?.rawImagePath ?: activePending?.rawFilePath

    var corners by remember(existingPage?.id, activePending?.tempId) {
        mutableStateOf(existingPage?.corners ?: activePending?.corners ?: QuadPoints.DEFAULT_INSET)
    }
    var rotationDegrees by remember(existingPage?.id, activePending?.tempId) {
        mutableIntStateOf(existingPage?.rotationDegrees ?: activePending?.rotationDegrees ?: 0)
    }
    var selectedFilter by remember(existingPage?.id, activePending?.tempId) {
        mutableStateOf(
            existingPage?.filter
                ?: activePending?.filter
                ?: repository.preferences.settings.value.defaultFilter,
        )
    }
    var brightness by remember(existingPage?.id, activePending?.tempId) {
        mutableFloatStateOf(existingPage?.brightness ?: activePending?.brightness ?: 0f)
    }
    var contrast by remember(existingPage?.id, activePending?.tempId) {
        mutableFloatStateOf(existingPage?.contrast ?: activePending?.contrast ?: 1f)
    }

    fun syncEditsBackToPending() {
        val current = activePending ?: return
        repository.updatePendingCapture(
            current.copy(
                corners = corners,
                rotationDegrees = rotationDegrees,
                filter = selectedFilter,
                brightness = brightness,
                contrast = contrast,
            ),
        )
    }

    // Load rotated raw bitmap for Crop view
    var rawRotatedBitmap by remember { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(rawPath, rotationDegrees) {
        if (rawPath == null) {
            rawRotatedBitmap = null
            return@LaunchedEffect
        }
        val loaded = withContext(Dispatchers.IO) {
            val base = ImageProcessor.decodeSampled(File(rawPath), ImageProcessor.MAX_PREVIEW_DIMENSION)
                ?: return@withContext null
            val rotated = ImageProcessor.rotateBitmap(base, rotationDegrees)
            if (rotated !== base) base.recycle()
            rotated
        }
        rawRotatedBitmap = loaded
    }

    // Load warped + filtered preview bitmap for Enhance view
    var enhancedPreviewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var isRenderingPreview by remember { mutableStateOf(false) }

    LaunchedEffect(step, rawPath, corners, rotationDegrees, selectedFilter, brightness, contrast) {
        if (step != EditorStep.ENHANCE || rawPath == null) return@LaunchedEffect
        isRenderingPreview = true
        val rendered = withContext(Dispatchers.Default) {
            ImageProcessor.renderProcessedPage(
                rawFile = File(rawPath),
                corners = corners,
                rotationDegrees = rotationDegrees,
                filter = selectedFilter,
                brightness = brightness,
                contrast = contrast,
                maxDimension = ImageProcessor.MAX_PREVIEW_DIMENSION,
            )
        }
        enhancedPreviewBitmap = rendered
        isRenderingPreview = false
    }

    DisposableEffect(Unit) {
        onDispose {
            rawRotatedBitmap = null
            enhancedPreviewBitmap = null
        }
    }

    // If all pending items got removed by the user, close gracefully
    LaunchedEffect(existingPage, pendingCaptures.size) {
        if (existingPage == null && pendingCaptures.isEmpty() && !isSaving && !hasCommitted) {
            onCancel()
        } else if (currentIndex >= pendingCaptures.size && pendingCaptures.isNotEmpty()) {
            currentIndex = pendingCaptures.lastIndex
        }
    }

    val totalPages = if (existingPage != null) 1 else pendingCaptures.size
    val titleText = when {
        existingPage != null -> if (step == EditorStep.CROP) "Adjust Crop" else "Enhance Page"
        totalPages > 1 -> "Page ${currentIndex + 1} of $totalPages"
        step == EditorStep.CROP -> "Crop Document"
        else -> "Enhance Scan"
    }

    Scaffold(
        containerColor = Color(0xFF0E1313),
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color(0xFF0E1313),
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White,
                    actionIconContentColor = Color.White,
                ),
                navigationIcon = {
                    IconButton(
                        onClick = {
                            if (step == EditorStep.ENHANCE && existingPage == null) {
                                syncEditsBackToPending()
                                step = EditorStep.CROP
                            } else {
                                if (existingPage == null) repository.clearPendingCaptures()
                                onCancel()
                            }
                        },
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                title = {
                    Text(titleText, fontWeight = FontWeight.SemiBold)
                },
                actions = {
                    if (existingPage == null && totalPages > 1 && activePending != null) {
                        IconButton(
                            onClick = {
                                repository.removePendingCapture(activePending.tempId)
                            },
                        ) {
                            Icon(Icons.Default.DeleteOutline, contentDescription = "Remove page", tint = Color(0xFFFFB4AB))
                        }
                    }
                },
            )
        },
        bottomBar = {
            Surface(
                color = Color(0xFF161D1D),
                contentColor = Color.White,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                ) {
                    // Batch page switcher strip when reviewing multiple pages
                    if (existingPage == null && pendingCaptures.size > 1) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(bottom = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            pendingCaptures.forEachIndexed { idx, _ ->
                                val selected = idx == currentIndex
                                Surface(
                                    onClick = {
                                        syncEditsBackToPending()
                                        currentIndex = idx
                                    },
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (selected) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.1f),
                                ) {
                                    Text(
                                        text = "Page ${idx + 1}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (selected) MaterialTheme.colorScheme.onPrimary else Color.White,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                    )
                                }
                            }
                        }
                    }

                    if (step == EditorStep.CROP) {
                        // Crop tool row
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                        ) {
                            ToolActionButton(
                                icon = Icons.Default.AutoFixHigh,
                                label = "Auto",
                                onClick = {
                                    rawRotatedBitmap?.let { bmp ->
                                        scope.launch {
                                            corners = withContext(Dispatchers.Default) {
                                                ImageProcessor.detectDocumentCorners(bmp)
                                            }
                                            syncEditsBackToPending()
                                        }
                                    }
                                },
                            )
                            ToolActionButton(
                                icon = Icons.Default.CropFree,
                                label = "Full",
                                onClick = {
                                    corners = QuadPoints.FULL
                                    syncEditsBackToPending()
                                },
                            )
                            ToolActionButton(
                                icon = Icons.AutoMirrored.Filled.RotateLeft,
                                label = "Left",
                                onClick = {
                                    rotationDegrees = (rotationDegrees + 270) % 360
                                    corners = ImageProcessor.rotateQuad90Ccw(corners)
                                    syncEditsBackToPending()
                                },
                            )
                            ToolActionButton(
                                icon = Icons.AutoMirrored.Filled.RotateRight,
                                label = "Right",
                                onClick = {
                                    rotationDegrees = (rotationDegrees + 90) % 360
                                    corners = ImageProcessor.rotateQuad90Cw(corners)
                                    syncEditsBackToPending()
                                },
                            )
                        }

                        Spacer(Modifier.height(12.dp))

                        Button(
                            onClick = {
                                syncEditsBackToPending()
                                step = EditorStep.ENHANCE
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Text("Preview & Enhance")
                            Spacer(Modifier.width(8.dp))
                            Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                    } else {
                        // Enhance mode: optional brightness/contrast sliders
                        AnimatedVisibility(visible = showAdjustSliders) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 10.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text("Brightness", style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.85f))
                                    TextButton(
                                        onClick = {
                                            brightness = 0f
                                            contrast = 1f
                                            syncEditsBackToPending()
                                        },
                                    ) {
                                        Text("Reset", color = Color(0xFF56D8D0))
                                    }
                                }
                                Slider(
                                    value = brightness,
                                    onValueChange = {
                                        brightness = it
                                        syncEditsBackToPending()
                                    },
                                    valueRange = -0.25f..0.25f,
                                )
                                Text("Contrast", style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.85f))
                                Slider(
                                    value = contrast,
                                    onValueChange = {
                                        contrast = it
                                        syncEditsBackToPending()
                                    },
                                    valueRange = 0.7f..1.5f,
                                )
                            }
                        }

                        // Filter preset strip
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            ScanFilter.entries.forEach { filter ->
                                val selected = selectedFilter == filter
                                FilterChip(
                                    selected = selected,
                                    onClick = {
                                        selectedFilter = filter
                                        syncEditsBackToPending()
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        containerColor = Color(0xFF232C2C),
                                        labelColor = Color.White.copy(alpha = 0.92f),
                                        selectedContainerColor = Color(0xFF56D8D0),
                                        selectedLabelColor = Color(0xFF002020),
                                    ),
                                    border = FilterChipDefaults.filterChipBorder(
                                        enabled = true,
                                        selected = selected,
                                        borderColor = Color.White.copy(alpha = 0.28f),
                                        selectedBorderColor = Color(0xFF56D8D0),
                                    ),
                                    label = {
                                        Text(
                                            text = filter.label,
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                        )
                                    },
                                )
                            }
                        }

                        Spacer(Modifier.height(10.dp))

                        // Secondary controls + Save button
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            OutlinedButton(
                                onClick = {
                                    syncEditsBackToPending()
                                    step = EditorStep.CROP
                                },
                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.35f)),
                                shape = RoundedCornerShape(12.dp),
                            ) {
                                Icon(
                                    Icons.Default.Crop,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("Crop", color = Color.White)
                            }

                            OutlinedButton(
                                onClick = { showAdjustSliders = !showAdjustSliders },
                                border = BorderStroke(
                                    1.dp,
                                    if (showAdjustSliders) Color(0xFF56D8D0) else Color.White.copy(alpha = 0.35f),
                                ),
                                shape = RoundedCornerShape(12.dp),
                            ) {
                                Icon(
                                    Icons.Default.Tune,
                                    contentDescription = "Adjust brightness and contrast",
                                    tint = if (showAdjustSliders) Color(0xFF56D8D0) else Color.White,
                                    modifier = Modifier.size(18.dp),
                                )
                            }

                            Button(
                                onClick = {
                                    scope.launch {
                                        isSaving = true
                                        hasCommitted = true
                                        syncEditsBackToPending()
                                        if (existingPage != null) {
                                            repository.updateExistingPage(
                                                pageId = existingPage.id,
                                                corners = corners,
                                                rotationDegrees = rotationDegrees,
                                                filter = selectedFilter,
                                                brightness = brightness,
                                                contrast = contrast,
                                            )
                                            isSaving = false
                                            onSavedExistingPage()
                                        } else {
                                            val savedDocId = repository.commitPendingCaptures()
                                            isSaving = false
                                            if (savedDocId != null) {
                                                onSavedDocument(savedDocId)
                                            } else {
                                                onCancel()
                                            }
                                        }
                                    }
                                },
                                enabled = !isSaving,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp),
                            ) {
                                if (isSaving) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        color = MaterialTheme.colorScheme.onPrimary,
                                        strokeWidth = 2.dp,
                                    )
                                } else {
                                    Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        when {
                                            existingPage != null -> "Save Changes"
                                            totalPages > 1 -> "Save $totalPages Pages"
                                            else -> "Save Scan"
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentAlignment = Alignment.Center,
        ) {
            if (step == EditorStep.CROP) {
                val bmp = rawRotatedBitmap
                if (bmp != null && !bmp.isRecycled) {
                    PerspectiveCropCanvas(
                        bitmap = bmp,
                        corners = corners,
                        onCornersChanged = { updated ->
                            corners = updated
                            syncEditsBackToPending()
                        },
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(16.dp),
                    )
                } else {
                    CircularProgressIndicator(color = Color(0xFF56D8D0))
                }
            } else {
                val preview = enhancedPreviewBitmap
                if (preview != null && !preview.isRecycled) {
                    Image(
                        bitmap = preview.asImageBitmap(),
                        contentDescription = "Enhanced scan preview",
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(16.dp),
                        contentScale = ContentScale.Fit,
                    )
                }
                if (isRenderingPreview) {
                    Surface(
                        color = Color.Black.copy(alpha = 0.55f),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                color = Color(0xFF56D8D0),
                                strokeWidth = 2.dp,
                            )
                            Text("Enhancing...", color = Color.White, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ToolActionButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 6.dp),
    ) {
        Icon(icon, contentDescription = label, tint = Color.White, modifier = Modifier.size(22.dp))
        Spacer(Modifier.height(3.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.85f))
    }
}

/**
 * Interactive 4-corner perspective cropper with midpoint edge handles and a precision magnifying loupe.
 */
@Composable
private fun PerspectiveCropCanvas(
    bitmap: Bitmap,
    corners: QuadPoints,
    onCornersChanged: (QuadPoints) -> Unit,
    modifier: Modifier = Modifier,
) {
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    var activeHandleIndex by remember { mutableIntStateOf(-1) } // 0..3 corners, 4..7 edge midpoints
    var currentCorners by remember { mutableStateOf(corners) }

    LaunchedEffect(corners) {
        currentCorners = corners
    }

    val imageRect = remember(canvasSize, bitmap.width, bitmap.height) {
        computeImageFitRect(
            bitmapWidth = bitmap.width.toFloat(),
            bitmapHeight = bitmap.height.toFloat(),
            canvasWidth = canvasSize.width.toFloat(),
            canvasHeight = canvasSize.height.toFloat(),
        )
    }

    fun normToScreen(p: PointNorm): Offset = Offset(
        x = imageRect.left + p.x * imageRect.width,
        y = imageRect.top + p.y * imageRect.height,
    )

    fun screenToNorm(o: Offset): PointNorm {
        val nx = ((o.x - imageRect.left) / imageRect.width.coerceAtLeast(1f)).coerceIn(0f, 1f)
        val ny = ((o.y - imageRect.top) / imageRect.height.coerceAtLeast(1f)).coerceIn(0f, 1f)
        return PointNorm(nx, ny)
    }

    Box(
        modifier = modifier
            .onSizeChanged { canvasSize = it }
            .pointerInput(imageRect) {
                detectDragGestures(
                    onDragStart = { startOffset ->
                        val pts = currentCorners.asList().map { normToScreen(it) }
                        val mids = listOf(
                            Offset((pts[0].x + pts[1].x) / 2f, (pts[0].y + pts[1].y) / 2f),
                            Offset((pts[1].x + pts[2].x) / 2f, (pts[1].y + pts[2].y) / 2f),
                            Offset((pts[2].x + pts[3].x) / 2f, (pts[2].y + pts[3].y) / 2f),
                            Offset((pts[3].x + pts[0].x) / 2f, (pts[3].y + pts[0].y) / 2f),
                        )
                        val touchRadiusPx = 44.dp.toPx()
                        var bestIdx = -1
                        var bestDist = touchRadiusPx
                        pts.forEachIndexed { i, p ->
                            val d = hypot(startOffset.x - p.x, startOffset.y - p.y)
                            if (d < bestDist) {
                                bestDist = d
                                bestIdx = i
                            }
                        }
                        if (bestIdx == -1) {
                            mids.forEachIndexed { i, m ->
                                val d = hypot(startOffset.x - m.x, startOffset.y - m.y)
                                if (d < bestDist) {
                                    bestDist = d
                                    bestIdx = 4 + i
                                }
                            }
                        }
                        activeHandleIndex = bestIdx
                    },
                    onDragEnd = { activeHandleIndex = -1 },
                    onDragCancel = { activeHandleIndex = -1 },
                    onDrag = { change, dragAmount ->
                        if (activeHandleIndex == -1) return@detectDragGestures
                        change.consume()
                        val list = currentCorners.asList().toMutableList()
                        val dxNorm = dragAmount.x / imageRect.width.coerceAtLeast(1f)
                        val dyNorm = dragAmount.y / imageRect.height.coerceAtLeast(1f)

                        if (activeHandleIndex in 0..3) {
                            val old = list[activeHandleIndex]
                            list[activeHandleIndex] = PointNorm(old.x + dxNorm, old.y + dyNorm).coerced()
                        } else if (activeHandleIndex in 4..7) {
                            val e = activeHandleIndex - 4
                            val i1 = e
                            val i2 = (e + 1) % 4
                            list[i1] = PointNorm(list[i1].x + dxNorm, list[i1].y + dyNorm).coerced()
                            list[i2] = PointNorm(list[i2].x + dxNorm, list[i2].y + dyNorm).coerced()
                        }

                        val candidate = QuadPoints.fromList(list)
                        if (ImageProcessor.isValidConvexQuad(candidate)) {
                            currentCorners = candidate
                            onCornersChanged(candidate)
                        }
                    },
                )
            },
    ) {
        val imageBitmap = remember(bitmap) { bitmap.asImageBitmap() }

        Canvas(modifier = Modifier.fillMaxSize()) {
            if (imageRect.width <= 1f || imageRect.height <= 1f) return@Canvas

            // Draw the document photo
            drawImage(
                image = imageBitmap,
                dstOffset = IntOffset(imageRect.left.roundToInt(), imageRect.top.roundToInt()),
                dstSize = IntSize(imageRect.width.roundToInt(), imageRect.height.roundToInt()),
            )

            val pts = currentCorners.asList().map { normToScreen(it) }
            val quadPath = Path().apply {
                moveTo(pts[0].x, pts[0].y)
                lineTo(pts[1].x, pts[1].y)
                lineTo(pts[2].x, pts[2].y)
                lineTo(pts[3].x, pts[3].y)
                close()
            }

            // Darken outside the selected quadrilateral
            clipPath(quadPath, clipOp = ClipOp.Difference) {
                drawRect(
                    color = Color.Black.copy(alpha = 0.56f),
                    topLeft = Offset(imageRect.left, imageRect.top),
                    size = Size(imageRect.width, imageRect.height),
                )
            }

            // Quadrilateral border
            val accent = Color(0xFF56D8D0)
            drawPath(
                path = quadPath,
                color = accent,
                style = Stroke(width = 2.5.dp.toPx()),
            )

            // Edge midpoint handles
            for (i in 0 until 4) {
                val a = pts[i]
                val b = pts[(i + 1) % 4]
                val mid = Offset((a.x + b.x) / 2f, (a.y + b.y) / 2f)
                val isSelected = activeHandleIndex == 4 + i
                drawCircle(
                    color = Color.White,
                    radius = if (isSelected) 9.dp.toPx() else 6.5.dp.toPx(),
                    center = mid,
                )
                drawCircle(
                    color = accent,
                    radius = if (isSelected) 6.dp.toPx() else 4.dp.toPx(),
                    center = mid,
                )
            }

            // Corner handles
            pts.forEachIndexed { idx, p ->
                val isSelected = activeHandleIndex == idx
                val outerR = if (isSelected) 16.dp.toPx() else 12.dp.toPx()
                val innerR = if (isSelected) 10.dp.toPx() else 7.dp.toPx()
                drawCircle(color = Color.White, radius = outerR, center = p)
                drawCircle(color = accent, radius = innerR, center = p)
            }
        }

        // Magnifying precision loupe while dragging a corner handle
        if (activeHandleIndex in 0..3) {
            val activeNorm = currentCorners.asList()[activeHandleIndex]
            val loupeAlign = if (activeNorm.x < 0.5f) Alignment.TopEnd else Alignment.TopStart
            MagnifierLoupe(
                bitmap = bitmap,
                focusNorm = activeNorm,
                modifier = Modifier
                    .align(loupeAlign)
                    .padding(12.dp),
            )
        }
    }
}

@Composable
private fun MagnifierLoupe(
    bitmap: Bitmap,
    focusNorm: PointNorm,
    modifier: Modifier = Modifier,
) {
    val imageBitmap = remember(bitmap) { bitmap.asImageBitmap() }
    val accent = Color(0xFF56D8D0)

    Box(
        modifier = modifier
            .size(116.dp)
            .clip(CircleShape)
            .border(3.dp, accent, CircleShape)
            .background(Color.Black),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val patchSize = (min(bitmap.width, bitmap.height) * 0.22f).roundToInt().coerceAtLeast(48)
            val cx = (focusNorm.x * bitmap.width).roundToInt()
            val cy = (focusNorm.y * bitmap.height).roundToInt()
            val srcLeft = (cx - patchSize / 2).coerceIn(0, (bitmap.width - patchSize).coerceAtLeast(0))
            val srcTop = (cy - patchSize / 2).coerceIn(0, (bitmap.height - patchSize).coerceAtLeast(0))
            val srcW = min(patchSize, bitmap.width - srcLeft).coerceAtLeast(1)
            val srcH = min(patchSize, bitmap.height - srcTop).coerceAtLeast(1)

            drawImage(
                image = imageBitmap,
                srcOffset = IntOffset(srcLeft, srcTop),
                srcSize = IntSize(srcW, srcH),
                dstOffset = IntOffset.Zero,
                dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
            )

            // Crosshair reticle
            val midX = size.width / 2f
            val midY = size.height / 2f
            val crossLen = 14.dp.toPx()
            drawLine(accent, Offset(midX - crossLen, midY), Offset(midX + crossLen, midY), 2.dp.toPx())
            drawLine(accent, Offset(midX, midY - crossLen), Offset(midX, midY + crossLen), 2.dp.toPx())
            drawCircle(accent, radius = 3.dp.toPx(), center = Offset(midX, midY))
        }
    }
}

private fun computeImageFitRect(
    bitmapWidth: Float,
    bitmapHeight: Float,
    canvasWidth: Float,
    canvasHeight: Float,
): Rect {
    if (bitmapWidth <= 0f || bitmapHeight <= 0f || canvasWidth <= 0f || canvasHeight <= 0f) {
        return Rect.Zero
    }
    val scale = min(canvasWidth / bitmapWidth, canvasHeight / bitmapHeight)
    val drawW = bitmapWidth * scale
    val drawH = bitmapHeight * scale
    val left = (canvasWidth - drawW) / 2f
    val top = (canvasHeight - drawH) / 2f
    return Rect(left, top, left + drawW, top + drawH)
}
