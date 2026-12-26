package com.copyimage.share.clipboard

import android.content.Context
import android.net.Uri
import com.copyimage.share.cache.ClipboardCacheManager
import com.copyimage.share.history.ClipHistoryEntry
import com.copyimage.share.history.ClipboardHistoryRepository
import com.copyimage.share.image.CopyStrategy
import com.copyimage.share.image.ImageFormat
import com.copyimage.share.image.ImageNormalizer
import com.copyimage.share.image.NormalizedImage
import com.copyimage.share.logging.FileTraceLogger
import com.copyimage.share.settings.CopySettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Unified, traced facade used by both [com.copyimage.share.ShareCopyActivity] and the
 * Image Clipboard Manager UI to copy incoming URIs or re-copy saved history entries.
 */
class CopyPipeline(context: Context) {
    private val appContext = context.applicationContext
    private val logger = FileTraceLogger.getInstance(appContext)
    private val settingsStore = CopySettingsStore.getInstance(appContext)
    private val historyRepo = ClipboardHistoryRepository.getInstance(appContext)
    private val writer = ClipboardImageWriter(appContext, logger)

    suspend fun copyUris(
        uris: List<Uri>,
        declaredMime: String? = null,
        sourceLabel: String = "Share Menu"
    ): List<ClipHistoryEntry> {
        val traceId = logger.newTraceId()
        val settings = settingsStore.current()
        val pinnedNames = historyRepo.pinnedFileNames()
        val cacheManager = ClipboardCacheManager(
            cacheRootDir = appContext.cacheDir,
            maxEntries = settings.maxHistoryEntries
        )
        val normalizer = ImageNormalizer(appContext.contentResolver, cacheManager, logger)

        val normalized = withContext(Dispatchers.IO) {
            uris.map { uri ->
                normalizer.normalizeToCache(
                    traceId = traceId,
                    sourceUri = uri,
                    declaredMime = declaredMime,
                    settings = settings,
                    protectedFileNames = pinnedNames
                )
            }
        }

        withContext(Dispatchers.Main.immediate) {
            writer.writeImagesToClipboard(traceId, normalized)
        }

        return withContext(Dispatchers.IO) {
            normalized.map { img ->
                historyRepo.recordCopy(
                    file = img.file,
                    format = img.format,
                    width = img.width,
                    height = img.height,
                    sourceLabel = sourceLabel,
                    maxUnpinnedOverride = settings.maxHistoryEntries
                )
            }
        }
    }

    suspend fun recopyEntry(entry: ClipHistoryEntry): ClipboardWriteResult {
        val traceId = logger.newTraceId()
        val format = runCatching { ImageFormat.valueOf(entry.formatName) }
            .getOrDefault(ImageFormat.PNG)
        val file = entry.file()
        val normalized = NormalizedImage(
            file = file,
            format = format,
            strategy = CopyStrategy.PASSTHROUGH,
            sourceBytes = file.length().toInt(),
            outputBytes = file.length().toInt(),
            width = entry.width,
            height = entry.height
        )
        val result = withContext(Dispatchers.Main.immediate) {
            writer.writeImagesToClipboard(traceId, listOf(normalized))
        }
        withContext(Dispatchers.IO) {
            historyRepo.markRecopied(entry.id)
        }
        return result
    }
}
