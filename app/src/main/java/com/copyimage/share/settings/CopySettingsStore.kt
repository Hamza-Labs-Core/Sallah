package com.copyimage.share.settings

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class OutputFormatMode {
    SMART,
    FORCE_PNG
}

data class CopySettings(
    val outputFormatMode: OutputFormatMode = OutputFormatMode.SMART,
    val maxDimensionPx: Int = 2560,
    val stripExifMetadata: Boolean = true,
    val maxHistoryEntries: Int = 20
)

class CopySettingsStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<CopySettings> = _settings.asStateFlow()

    fun current(): CopySettings = _settings.value

    fun update(transform: (CopySettings) -> CopySettings): CopySettings {
        val next = transform(_settings.value)
        prefs.edit()
            .putString(KEY_FORMAT_MODE, next.outputFormatMode.name)
            .putInt(KEY_MAX_DIMENSION, next.maxDimensionPx)
            .putBoolean(KEY_STRIP_EXIF, next.stripExifMetadata)
            .putInt(KEY_MAX_HISTORY, next.maxHistoryEntries)
            .apply()
        _settings.value = next
        return next
    }

    private fun load(): CopySettings {
        val modeName = prefs.getString(KEY_FORMAT_MODE, OutputFormatMode.SMART.name)
        val mode = runCatching { OutputFormatMode.valueOf(modeName ?: "") }
            .getOrDefault(OutputFormatMode.SMART)
        return CopySettings(
            outputFormatMode = mode,
            maxDimensionPx = prefs.getInt(KEY_MAX_DIMENSION, 2560).coerceIn(720, 4096),
            stripExifMetadata = prefs.getBoolean(KEY_STRIP_EXIF, true),
            maxHistoryEntries = prefs.getInt(KEY_MAX_HISTORY, 20).coerceIn(5, 50)
        )
    }

    companion object {
        private const val PREFS_NAME = "copy_image_settings"
        private const val KEY_FORMAT_MODE = "output_format_mode"
        private const val KEY_MAX_DIMENSION = "max_dimension_px"
        private const val KEY_STRIP_EXIF = "strip_exif_metadata"
        private const val KEY_MAX_HISTORY = "max_history_entries"

        @Volatile
        private var instance: CopySettingsStore? = null

        fun getInstance(context: Context): CopySettingsStore {
            return instance ?: synchronized(this) {
                instance ?: CopySettingsStore(context).also { instance = it }
            }
        }

        internal fun resetForTest() {
            synchronized(this) { instance = null }
        }
    }
}
