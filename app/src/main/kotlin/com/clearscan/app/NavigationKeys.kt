package com.clearscan.app

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

@Serializable data object LibraryRoute : NavKey

@Serializable data class ScannerRoute(val targetDocumentId: String? = null) : NavKey

@Serializable data class EditorRoute(val existingPageId: String? = null) : NavKey

@Serializable data class DocumentDetailRoute(val documentId: String) : NavKey

@Serializable data object SettingsRoute : NavKey
