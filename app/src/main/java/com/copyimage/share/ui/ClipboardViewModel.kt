package com.copyimage.share.ui

import android.app.Application
import android.net.Uri
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.copyimage.share.R
import com.copyimage.share.clipboard.CopyPipeline
import com.copyimage.share.history.ClipHistoryEntry
import com.copyimage.share.history.ClipboardHistoryRepository
import com.copyimage.share.logging.FileTraceLogger
import com.copyimage.share.settings.CopySettings
import com.copyimage.share.settings.CopySettingsStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal class ClipboardViewModel(app: Application) : AndroidViewModel(app) {
    private val logger = FileTraceLogger.getInstance(app)
    private val history = ClipboardHistoryRepository.getInstance(app)
    private val preferences = CopySettingsStore.getInstance(app)
    private val pipeline = CopyPipeline(app)
    private val feedback = Channel<String>(Channel.CONFLATED)
    private val copying = MutableStateFlow(false)
    private val mutation = Mutex()

    val entries = history.entries
    val settings = preferences.settings
    val messages = feedback.receiveAsFlow()
    val busy = copying.asStateFlow()

    fun trace(event: String) {
        viewModelScope.launch(Dispatchers.IO) { logger.info(logger.newTraceId(), event) }
    }

    fun notifyUser(message: String) {
        feedback.trySend(message)
    }

    fun refresh() {
        viewModelScope.launch(Dispatchers.IO) { history.refresh() }
    }

    fun changeSettings(update: (CopySettings) -> CopySettings) {
        preferences.update(update)
        trace("ui_settings_change")
    }

    fun togglePin(entry: ClipHistoryEntry) = changeHistory("ui_pin_toggle") {
        if (history.togglePin(entry.id) == null) notifyUser("Image no longer available")
    }

    fun delete(entry: ClipHistoryEntry) = changeHistory("ui_delete") {
        notifyUser(if (history.deleteEntry(entry.id)) "Image deleted" else "Image no longer available")
    }

    fun clear(includePinned: Boolean) = changeHistory("ui_clear_history") {
        val count = if (includePinned) history.clearAll() else history.clearUnpinned()
        notifyUser(if (count == 1) "1 image removed" else "$count images removed")
    }

    private fun changeHistory(event: String, action: () -> Unit) {
        trace(event)
        viewModelScope.launch(Dispatchers.IO) { mutation.withLock { action() } }
    }

    fun pick(uris: List<Uri>) {
        if (uris.isEmpty()) return
        // Some document pickers ignore the requested selection limit.
        if (uris.size > MAX_PICK) return notifyUser("Choose up to $MAX_PICK images at a time")
        copy { pipeline.copyUris(uris, "image/*", "Photo picker").size }
    }

    fun savePaste(uri: Uri) {
        trace("ui_save_paste")
        copy { pipeline.copyUris(listOf(uri), "image/*", "Paste test").size }
    }

    fun recopy(entry: ClipHistoryEntry) {
        trace("ui_recopy")
        copy {
            check(entry.file().isFile)
            pipeline.recopyEntry(entry)
            1
        }
    }

    private fun copy(action: suspend () -> Int) {
        if (!copying.compareAndSet(false, true)) return
        viewModelScope.launch {
            try {
                val count = withContext(Dispatchers.IO) { mutation.withLock { action() } }
                // On Android 13+ the system already shows a clipboard preview.
                if (Build.VERSION.SDK_INT < 33) {
                    val app = getApplication<Application>()
                    notifyUser(if (count == 1) app.getString(R.string.toast_copied_single)
                        else app.getString(R.string.toast_copied_multiple, count))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                trace("ui_copy_failed")
                notifyUser("Couldn’t copy this image. Check that it’s still available.")
                refresh()
            } finally {
                copying.value = false
            }
        }
    }

    companion object {
        const val MAX_PICK = 10
    }
}
