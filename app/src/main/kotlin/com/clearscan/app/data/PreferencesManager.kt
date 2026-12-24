package com.clearscan.app.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class AppSettings(
    val defaultFilter: ScanFilter = ScanFilter.MAGIC_COLOR,
    val defaultPageSize: ExportPageSize = ExportPageSize.AUTO_FIT,
    val defaultQuality: ExportQuality = ExportQuality.BALANCED,
    val appLockEnabled: Boolean = false,
    val gridViewEnabled: Boolean = true,
)

class PreferencesManager(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("clearscan_prefs", Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(readSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private fun readSettings(): AppSettings {
        val filterName = prefs.getString(KEY_FILTER, ScanFilter.MAGIC_COLOR.name)
        val sizeName = prefs.getString(KEY_PAGE_SIZE, ExportPageSize.AUTO_FIT.name)
        val qualityName = prefs.getString(KEY_QUALITY, ExportQuality.BALANCED.name)
        return AppSettings(
            defaultFilter = runCatching { ScanFilter.valueOf(filterName ?: "") }.getOrDefault(ScanFilter.MAGIC_COLOR),
            defaultPageSize = runCatching { ExportPageSize.valueOf(sizeName ?: "") }.getOrDefault(ExportPageSize.AUTO_FIT),
            defaultQuality = runCatching { ExportQuality.valueOf(qualityName ?: "") }.getOrDefault(ExportQuality.BALANCED),
            appLockEnabled = prefs.getBoolean(KEY_APP_LOCK, false),
            gridViewEnabled = prefs.getBoolean(KEY_GRID_VIEW, true),
        )
    }

    fun setDefaultFilter(filter: ScanFilter) {
        prefs.edit().putString(KEY_FILTER, filter.name).apply()
        _settings.value = readSettings()
    }

    fun setDefaultPageSize(size: ExportPageSize) {
        prefs.edit().putString(KEY_PAGE_SIZE, size.name).apply()
        _settings.value = readSettings()
    }

    fun setDefaultQuality(quality: ExportQuality) {
        prefs.edit().putString(KEY_QUALITY, quality.name).apply()
        _settings.value = readSettings()
    }

    fun setAppLockEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_APP_LOCK, enabled).apply()
        _settings.value = readSettings()
    }

    fun setGridViewEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_GRID_VIEW, enabled).apply()
        _settings.value = readSettings()
    }

    companion object {
        private const val KEY_FILTER = "default_filter"
        private const val KEY_PAGE_SIZE = "default_page_size"
        private const val KEY_QUALITY = "default_quality"
        private const val KEY_APP_LOCK = "app_lock_enabled"
        private const val KEY_GRID_VIEW = "grid_view_enabled"
    }
}
