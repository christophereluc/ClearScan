package com.clearscan.app

import androidx.compose.runtime.Composable
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.ui.NavDisplay
import com.clearscan.app.data.DocumentRepository
import com.clearscan.app.ui.detail.DocumentDetailScreen
import com.clearscan.app.ui.editor.CropEnhanceScreen
import com.clearscan.app.ui.library.LibraryScreen
import com.clearscan.app.ui.scanner.CameraScannerScreen
import com.clearscan.app.ui.settings.SettingsScreen

@Composable
fun MainNavigation(repository: DocumentRepository) {
    val backStack = rememberNavBackStack(LibraryRoute)

    NavDisplay(
        backStack = backStack,
        onBack = {
            if (backStack.size > 1) {
                backStack.removeLastOrNull()
            }
        },
        entryProvider = entryProvider {
            entry<LibraryRoute> {
                LibraryScreen(
                    repository = repository,
                    onOpenScanner = { backStack.add(ScannerRoute(targetDocumentId = null)) },
                    onOpenEditorForPending = { backStack.add(EditorRoute(existingPageId = null)) },
                    onOpenDocument = { docId -> backStack.add(DocumentDetailRoute(docId)) },
                    onOpenSettings = { backStack.add(SettingsRoute) },
                )
            }

            entry<ScannerRoute> { route ->
                CameraScannerScreen(
                    repository = repository,
                    targetDocumentId = route.targetDocumentId,
                    onClose = { backStack.removeLastOrNull() },
                    onProceedToReview = {
                        // Replace Scanner with Editor so back returns cleanly
                        backStack.removeLastOrNull()
                        backStack.add(EditorRoute(existingPageId = null))
                    },
                )
            }

            entry<EditorRoute> { route ->
                CropEnhanceScreen(
                    repository = repository,
                    existingPageId = route.existingPageId,
                    onCancel = { backStack.removeLastOrNull() },
                    onSavedDocument = { docId ->
                        backStack.removeLastOrNull()
                        val alreadyViewing = backStack.lastOrNull() == DocumentDetailRoute(docId)
                        if (!alreadyViewing) {
                            backStack.add(DocumentDetailRoute(docId))
                        }
                    },
                    onSavedExistingPage = { backStack.removeLastOrNull() },
                )
            }

            entry<DocumentDetailRoute> { route ->
                DocumentDetailScreen(
                    documentId = route.documentId,
                    repository = repository,
                    onBack = { backStack.removeLastOrNull() },
                    onEditPage = { pageId -> backStack.add(EditorRoute(existingPageId = pageId)) },
                    onAddPageViaCamera = { docId -> backStack.add(ScannerRoute(targetDocumentId = docId)) },
                    onOpenEditorForPending = { backStack.add(EditorRoute(existingPageId = null)) },
                )
            }

            entry<SettingsRoute> {
                SettingsScreen(
                    repository = repository,
                    onBack = { backStack.removeLastOrNull() },
                )
            }
        },
    )
}
