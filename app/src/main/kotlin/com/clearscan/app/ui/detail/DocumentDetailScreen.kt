package com.clearscan.app.ui.detail

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.Crop
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.clearscan.app.data.DocumentRepository
import com.clearscan.app.data.ScanPage
import com.clearscan.app.ui.components.LocalScanImage
import com.clearscan.app.ui.library.MoveFolderDialog
import com.clearscan.app.ui.library.RenameDocumentDialog
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DocumentDetailScreen(
    documentId: String,
    repository: DocumentRepository,
    onBack: () -> Unit,
    onEditPage: (pageId: String) -> Unit,
    onAddPageViaCamera: (documentId: String) -> Unit,
    onOpenEditorForPending: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val documents by repository.documents.collectAsState()
    val folders by repository.folders.collectAsState()
    val document = remember(documents, documentId) { documents.firstOrNull { it.id == documentId } }

    if (document == null) {
        LaunchedEffect(Unit) { onBack() }
        return
    }

    val pages = document.pages
    val pagerState = rememberPagerState(pageCount = { pages.size.coerceAtLeast(1) })
    val activePageIndex = pagerState.currentPage.coerceIn(0, (pages.size - 1).coerceAtLeast(0))
    val activePage = pages.getOrNull(activePageIndex)
    val folder = remember(folders, document.folderId) { folders.firstOrNull { it.id == document.folderId } }

    var showRenameDialog by remember { mutableStateOf(false) }
    var showMoveFolderDialog by remember { mutableStateOf(false) }
    var showExportSheet by remember { mutableStateOf(false) }
    var showAddPageSheet by remember { mutableStateOf(false) }
    var showDeletePageConfirm by remember { mutableStateOf(false) }
    var showOcrSheet by remember { mutableStateOf(false) }
    var isRunningOcr by remember { mutableStateOf(false) }

    val galleryAddLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 20),
    ) { uris ->
        if (uris.isNotEmpty()) {
            scope.launch {
                repository.startCaptureSession(targetDocId = document.id)
                val staged = repository.stageGalleryUris(uris, targetDocId = document.id)
                if (staged.isNotEmpty()) {
                    onOpenEditorForPending()
                }
            }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to library")
                    }
                },
                title = {
                    Column(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { showRenameDialog = true }
                            .padding(vertical = 2.dp, horizontal = 4.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = document.title,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            Icon(
                                imageVector = Icons.Outlined.Edit,
                                contentDescription = "Rename",
                                modifier = Modifier.size(14.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            text = buildString {
                                append("Page ${activePageIndex + 1} of ${pages.size}")
                                if (folder != null) append(" • ${folder.name}")
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { showMoveFolderDialog = true }) {
                        Icon(Icons.AutoMirrored.Outlined.DriveFileMove, contentDescription = "Move to folder")
                    }
                    IconButton(onClick = { showExportSheet = true }) {
                        Icon(
                            Icons.Outlined.PictureAsPdf,
                            contentDescription = "Export PDF",
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                },
            )
        },
        bottomBar = {
            Surface(
                tonalElevation = 3.dp,
                shadowElevation = 4.dp,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(top = 8.dp, bottom = 10.dp),
                ) {
                    // Thumbnail filmstrip + page reorder controls + Add page tile
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        LazyRow(
                            modifier = Modifier.weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(vertical = 2.dp),
                        ) {
                            itemsIndexed(pages, key = { _, p -> p.id }) { idx, page ->
                                val selected = idx == activePageIndex
                                Box(
                                    modifier = Modifier
                                        .width(48.dp)
                                        .height(62.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .border(
                                            width = if (selected) 2.5.dp else 1.dp,
                                            color = if (selected) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.outlineVariant
                                            },
                                            shape = RoundedCornerShape(8.dp),
                                        )
                                        .clickable {
                                            scope.launch { pagerState.animateScrollToPage(idx) }
                                        },
                                ) {
                                    LocalScanImage(
                                        path = page.thumbnailPath,
                                        version = page.updatedAt,
                                        maxDim = 180,
                                        contentDescription = "Page ${idx + 1}",
                                        modifier = Modifier.fillMaxSize(),
                                        contentScale = ContentScale.Crop,
                                    )
                                    Surface(
                                        color = Color.Black.copy(alpha = 0.65f),
                                        shape = RoundedCornerShape(topStart = 6.dp),
                                        modifier = Modifier.align(Alignment.BottomEnd),
                                    ) {
                                        Text(
                                            text = "${idx + 1}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Color.White,
                                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                                        )
                                    }
                                }
                            }

                            // Add page card
                            item {
                                Surface(
                                    onClick = { showAddPageSheet = true },
                                    shape = RoundedCornerShape(8.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f),
                                    modifier = Modifier
                                        .width(48.dp)
                                        .height(62.dp),
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            Icons.Default.Add,
                                            contentDescription = "Add page",
                                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                        )
                                    }
                                }
                            }
                        }

                        if (pages.size > 1) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    enabled = activePageIndex > 0,
                                    onClick = {
                                        val target = activePageIndex - 1
                                        scope.launch {
                                            repository.reorderPage(document.id, activePageIndex, target)
                                            pagerState.animateScrollToPage(target)
                                        }
                                    },
                                    modifier = Modifier.size(34.dp),
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Move page left")
                                }
                                IconButton(
                                    enabled = activePageIndex < pages.lastIndex,
                                    onClick = {
                                        val target = activePageIndex + 1
                                        scope.launch {
                                            repository.reorderPage(document.id, activePageIndex, target)
                                            pagerState.animateScrollToPage(target)
                                        }
                                    },
                                    modifier = Modifier.size(34.dp),
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Move page right")
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(8.dp))

                    // Primary per-page action bar
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                    ) {
                        DetailActionItem(
                            icon = Icons.Outlined.Crop,
                            label = "Edit",
                            onClick = { activePage?.let { onEditPage(it.id) } },
                        )
                        DetailActionItem(
                            icon = Icons.Outlined.TextFields,
                            label = if (activePage?.ocrText?.isNotBlank() == true) "View OCR" else "OCR Text",
                            highlight = activePage?.ocrText?.isNotBlank() == true,
                            onClick = {
                                val page = activePage ?: return@DetailActionItem
                                showOcrSheet = true
                                if (page.ocrText.isBlank()) {
                                    scope.launch {
                                        isRunningOcr = true
                                        runCatching { repository.runOcrOnPage(page.id) }
                                            .onFailure {
                                                snackbarHostState.showSnackbar("OCR failed: ${it.localizedMessage ?: "unknown error"}")
                                            }
                                        isRunningOcr = false
                                    }
                                }
                            },
                        )
                        DetailActionItem(
                            icon = Icons.Outlined.PictureAsPdf,
                            label = "Export PDF",
                            onClick = { showExportSheet = true },
                        )
                        DetailActionItem(
                            icon = Icons.Outlined.DeleteOutline,
                            label = "Delete",
                            isDestructive = true,
                            onClick = { showDeletePageConfirm = true },
                        )
                    }
                }
            }
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(MaterialTheme.colorScheme.surfaceContainerLow),
        ) {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize(),
            ) { pageIdx ->
                val page = pages.getOrNull(pageIdx)
                if (page != null) {
                    ZoomablePageViewer(
                        page = page,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }

            // Subtle filter pill in top-right of page viewport
            if (activePage != null) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                    tonalElevation = 2.dp,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(12.dp),
                ) {
                    Text(
                        text = activePage.filter.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }
        }
    }

    // Dialogs & Sheets
    if (showRenameDialog) {
        RenameDocumentDialog(
            initialTitle = document.title,
            onDismiss = { showRenameDialog = false },
            onConfirm = { newTitle ->
                scope.launch {
                    repository.renameDocument(document.id, newTitle)
                    showRenameDialog = false
                }
            },
        )
    }

    if (showMoveFolderDialog) {
        MoveFolderDialog(
            currentFolderId = document.folderId,
            folders = folders,
            onDismiss = { showMoveFolderDialog = false },
            onSelect = { folderId ->
                scope.launch {
                    repository.moveDocumentToFolder(document.id, folderId)
                    showMoveFolderDialog = false
                }
            },
        )
    }

    if (showExportSheet) {
        ExportPdfSheet(
            document = document,
            activePage = activePage,
            repository = repository,
            onDismiss = { showExportSheet = false },
            onFeedback = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } },
        )
    }

    if (showAddPageSheet) {
        ModalBottomSheet(
            onDismissRequest = { showAddPageSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "Add Pages to \"${document.title}\"",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Button(
                    onClick = {
                        showAddPageSheet = false
                        repository.startCaptureSession(targetDocId = document.id)
                        onAddPageViaCamera(document.id)
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Icon(Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Scan with Camera")
                }
                OutlinedButton(
                    onClick = {
                        showAddPageSheet = false
                        galleryAddLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Icon(Icons.Outlined.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Import from Photos")
                }
            }
        }
    }

    if (showDeletePageConfirm && activePage != null) {
        AlertDialog(
            onDismissRequest = { showDeletePageConfirm = false },
            title = { Text(if (pages.size == 1) "Delete document?" else "Delete page ${activePageIndex + 1}?") },
            text = {
                Text(
                    if (pages.size == 1) {
                        "This is the only page in \"${document.title}\". Deleting it will remove the entire document."
                    } else {
                        "This scanned page will be permanently deleted."
                    },
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        scope.launch {
                            val docDeleted = repository.deletePage(document.id, activePage.id)
                            showDeletePageConfirm = false
                            if (docDeleted) onBack()
                        }
                    },
                ) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeletePageConfirm = false }) { Text("Cancel") }
            },
        )
    }

    if (showOcrSheet && activePage != null) {
        OcrTextBottomSheet(
            page = activePage,
            isLoading = isRunningOcr,
            onDismiss = { showOcrSheet = false },
            onRescan = {
                scope.launch {
                    isRunningOcr = true
                    runCatching { repository.runOcrOnPage(activePage.id) }
                    isRunningOcr = false
                }
            },
            onSaveEditedText = { updatedText ->
                scope.launch {
                    repository.savePageOcrText(activePage.id, updatedText)
                    snackbarHostState.showSnackbar("OCR text saved & indexed for search")
                }
            },
            onCopy = { text ->
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("ClearScan OCR", text))
                scope.launch { snackbarHostState.showSnackbar("Copied to clipboard") }
            },
            onShare = { text ->
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, text)
                    putExtra(Intent.EXTRA_SUBJECT, document.title)
                }
                context.startActivity(Intent.createChooser(intent, "Share Extracted Text"))
            },
        )
    }
}

@Composable
private fun ZoomablePageViewer(page: ScanPage, modifier: Modifier = Modifier) {
    var scale by remember(page.id) { mutableFloatStateOf(1f) }
    var offset by remember(page.id) { mutableStateOf(Offset.Zero) }

    val transformState = rememberTransformableState { zoomChange, panChange, _ ->
        val nextScale = (scale * zoomChange).coerceIn(1f, 4f)
        scale = nextScale
        offset = if (nextScale > 1.01f) {
            Offset(
                x = (offset.x + panChange.x).coerceIn(-600f * nextScale, 600f * nextScale),
                y = (offset.y + panChange.y).coerceIn(-900f * nextScale, 900f * nextScale),
            )
        } else {
            Offset.Zero
        }
    }

    Box(
        modifier = modifier
            .pointerInput(page.id) {
                detectTapGestures(
                    onDoubleTap = {
                        if (scale > 1.2f) {
                            scale = 1f
                            offset = Offset.Zero
                        } else {
                            scale = 2.4f
                        }
                    },
                )
            }
            .then(
                if (scale > 1.02f) Modifier.transformable(state = transformState) else Modifier,
            )
            .padding(16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shadowElevation = 4.dp,
            shape = RoundedCornerShape(6.dp),
            color = Color.White,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offset.x
                    translationY = offset.y
                },
        ) {
            LocalScanImage(
                path = page.processedImagePath,
                version = page.updatedAt,
                maxDim = 1800,
                contentDescription = "Page ${page.pageIndex + 1}",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Fit,
            )
        }
    }
}

@Composable
private fun DetailActionItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    highlight: Boolean = false,
    isDestructive: Boolean = false,
    onClick: () -> Unit,
) {
    val tint = when {
        isDestructive -> MaterialTheme.colorScheme.error
        highlight -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurface
    }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(22.dp))
        Spacer(Modifier.height(3.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = tint,
            fontWeight = if (highlight) FontWeight.SemiBold else FontWeight.Normal,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OcrTextBottomSheet(
    page: ScanPage,
    isLoading: Boolean,
    onDismiss: () -> Unit,
    onRescan: () -> Unit,
    onSaveEditedText: (String) -> Unit,
    onCopy: (String) -> Unit,
    onShare: (String) -> Unit,
) {
    var editedText by remember(page.id, page.ocrText) { mutableStateOf(page.ocrText) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text(
                        text = "Extracted Text (On-Device OCR)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "Runs 100% offline • Automatically indexed for search",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onRescan, enabled = !isLoading) {
                    Icon(Icons.Default.Refresh, contentDescription = "Re-run OCR")
                }
            }

            Spacer(Modifier.height(14.dp))

            if (isLoading) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(180.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator()
                        Spacer(Modifier.height(12.dp))
                        Text("Recognizing text on device...", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            } else {
                OutlinedTextField(
                    value = editedText,
                    onValueChange = { editedText = it },
                    placeholder = { Text("No readable text detected on this page. Try enhancing contrast or rescanning.") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp),
                )

                Spacer(Modifier.height(14.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = { onCopy(editedText) },
                        enabled = editedText.isNotBlank(),
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Copy")
                    }
                    OutlinedButton(
                        onClick = { onShare(editedText) },
                        enabled = editedText.isNotBlank(),
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Icon(Icons.Outlined.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Share")
                    }
                    if (editedText != page.ocrText) {
                        Button(
                            onClick = { onSaveEditedText(editedText) },
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Text("Save")
                        }
                    }
                }
            }
        }
    }
}
