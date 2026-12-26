package com.copyimage.share.history

import android.content.Context
import com.copyimage.share.cache.ClipboardCacheManager
import com.copyimage.share.image.ImageFormat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.util.UUID

data class ClipHistoryEntry(
    val id: String,
    val fileName: String,
    val filePath: String,
    val mimeType: String,
    val formatName: String,
    val width: Int,
    val height: Int,
    val sizeBytes: Long,
    val copiedAtMs: Long,
    val isPinned: Boolean,
    val sourceLabel: String
) {
    fun file(): File = File(filePath)
}

/**
 * Manages persistent metadata and pin state for copied images stored in
 * `cacheDir/clipboard_images/`. Pinned entries are never auto-pruned.
 */
class ClipboardHistoryRepository(
    private val cacheRootDir: File,
    private val maxUnpinnedEntries: Int = DEFAULT_MAX_UNPINNED
) {
    private val lock = Any()
    private val imagesDir = File(cacheRootDir, ClipboardCacheManager.SUBDIR_NAME)
    private val indexFile = File(imagesDir, INDEX_FILE_NAME)

    private val _entries = MutableStateFlow<List<ClipHistoryEntry>>(emptyList())
    val entries: StateFlow<List<ClipHistoryEntry>> = _entries.asStateFlow()

    init {
        refresh()
    }

    fun refresh(): List<ClipHistoryEntry> = synchronized(lock) {
        val loaded = readIndexLocked().filter { it.file().exists() }
        val sorted = sortEntries(loaded)
        if (sorted.size != loaded.size) {
            writeIndexLocked(sorted)
        }
        _entries.value = sorted
        sorted
    }

    fun recordCopy(
        file: File,
        format: ImageFormat,
        width: Int = 0,
        height: Int = 0,
        sourceLabel: String = "Share Menu",
        nowMs: Long = System.currentTimeMillis(),
        maxUnpinnedOverride: Int = maxUnpinnedEntries
    ): ClipHistoryEntry = synchronized(lock) {
        val current = readIndexLocked().filter { it.file().exists() }.toMutableList()
        val entry = ClipHistoryEntry(
            id = UUID.randomUUID().toString(),
            fileName = file.name,
            filePath = file.absolutePath,
            mimeType = format.mimeType,
            formatName = format.name,
            width = width,
            height = height,
            sizeBytes = file.length(),
            copiedAtMs = nowMs,
            isPinned = false,
            sourceLabel = sourceLabel
        )
        current.add(0, entry)

        val pruned = pruneExcessUnpinnedLocked(current, maxUnpinnedOverride)
        val sorted = sortEntries(pruned)
        writeIndexLocked(sorted)
        _entries.value = sorted
        entry
    }

    fun markRecopied(id: String, nowMs: Long = System.currentTimeMillis()): ClipHistoryEntry? =
        synchronized(lock) {
            val current = readIndexLocked().filter { it.file().exists() }.toMutableList()
            val idx = current.indexOfFirst { it.id == id }
            if (idx == -1) return null
            val updated = current[idx].copy(copiedAtMs = nowMs)
            current[idx] = updated
            val sorted = sortEntries(current)
            writeIndexLocked(sorted)
            _entries.value = sorted
            updated
        }

    fun togglePin(id: String): ClipHistoryEntry? = synchronized(lock) {
        val current = readIndexLocked().filter { it.file().exists() }.toMutableList()
        val idx = current.indexOfFirst { it.id == id }
        if (idx == -1) return null
        val toggled = current[idx].copy(isPinned = !current[idx].isPinned)
        current[idx] = toggled
        val sorted = sortEntries(current)
        writeIndexLocked(sorted)
        _entries.value = sorted
        toggled
    }

    fun deleteEntry(id: String): Boolean = synchronized(lock) {
        val current = readIndexLocked().toMutableList()
        val target = current.firstOrNull { it.id == id } ?: return false
        current.removeAll { it.id == id }
        runCatching { target.file().delete() }
        val sorted = sortEntries(current.filter { it.file().exists() })
        writeIndexLocked(sorted)
        _entries.value = sorted
        true
    }

    fun clearUnpinned(): Int = synchronized(lock) {
        val current = readIndexLocked()
        val toKeep = mutableListOf<ClipHistoryEntry>()
        var removed = 0
        for (entry in current) {
            if (entry.isPinned && entry.file().exists()) {
                toKeep.add(entry)
            } else {
                runCatching { entry.file().delete() }
                removed++
            }
        }
        val sorted = sortEntries(toKeep)
        writeIndexLocked(sorted)
        _entries.value = sorted
        removed
    }

    fun clearAll(): Int = synchronized(lock) {
        val current = readIndexLocked()
        var removed = 0
        for (entry in current) {
            runCatching { entry.file().delete() }
            removed++
        }
        imagesDir.listFiles()?.filter { it.isFile && it.name != INDEX_FILE_NAME }?.forEach {
            runCatching { it.delete() }
        }
        writeIndexLocked(emptyList())
        _entries.value = emptyList()
        removed
    }

    fun pinnedFileNames(): Set<String> = synchronized(lock) {
        readIndexLocked().filter { it.isPinned }.map { it.fileName }.toSet()
    }

    private fun pruneExcessUnpinnedLocked(
        list: List<ClipHistoryEntry>,
        limit: Int
    ): List<ClipHistoryEntry> {
        val pinned = list.filter { it.isPinned }
        val unpinned = list.filterNot { it.isPinned }.sortedByDescending { it.copiedAtMs }
        val keptUnpinned = unpinned.take(limit.coerceAtLeast(1))
        val droppedUnpinned = unpinned.drop(limit.coerceAtLeast(1))
        droppedUnpinned.forEach { stale -> runCatching { stale.file().delete() } }
        return pinned + keptUnpinned
    }

    private fun sortEntries(list: List<ClipHistoryEntry>): List<ClipHistoryEntry> {
        return list.sortedWith(
            compareByDescending<ClipHistoryEntry> { it.isPinned }
                .thenByDescending { it.copiedAtMs }
        )
    }

    private fun readIndexLocked(): List<ClipHistoryEntry> {
        if (!indexFile.exists()) return emptyList()
        return try {
            indexFile.readLines()
                .filter { it.isNotBlank() }
                .mapNotNull { decodeLine(it) }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private fun writeIndexLocked(list: List<ClipHistoryEntry>) {
        try {
            imagesDir.mkdirs()
            val payload = list.joinToString("\n") { encodeLine(it) }
            val tmp = File(imagesDir, "$INDEX_FILE_NAME.tmp")
            tmp.writeText(payload)
            if (!tmp.renameTo(indexFile)) {
                tmp.copyTo(indexFile, overwrite = true)
                tmp.delete()
            }
        } catch (_: Throwable) {
            // Never crash clipboard operations due to history index persistence failure.
        }
    }

    private fun encodeLine(e: ClipHistoryEntry): String {
        fun esc(s: String): String = s.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n")
        return listOf(
            esc(e.id),
            esc(e.fileName),
            esc(e.filePath),
            esc(e.mimeType),
            esc(e.formatName),
            e.width.toString(),
            e.height.toString(),
            e.sizeBytes.toString(),
            e.copiedAtMs.toString(),
            e.isPinned.toString(),
            esc(e.sourceLabel)
        ).joinToString("\t")
    }

    private fun decodeLine(line: String): ClipHistoryEntry? {
        val parts = line.split("\t")
        if (parts.size < 11) return null
        fun unesc(s: String): String = s.replace("\\n", "\n").replace("\\t", "\t").replace("\\\\", "\\")
        return try {
            ClipHistoryEntry(
                id = unesc(parts[0]),
                fileName = unesc(parts[1]),
                filePath = unesc(parts[2]),
                mimeType = unesc(parts[3]),
                formatName = unesc(parts[4]),
                width = parts[5].toInt(),
                height = parts[6].toInt(),
                sizeBytes = parts[7].toLong(),
                copiedAtMs = parts[8].toLong(),
                isPinned = parts[9].toBoolean(),
                sourceLabel = unesc(parts[10])
            )
        } catch (_: Throwable) {
            null
        }
    }

    companion object {
        const val INDEX_FILE_NAME = "history_index.tsv"
        const val DEFAULT_MAX_UNPINNED = 20

        @Volatile
        private var instance: ClipboardHistoryRepository? = null

        fun getInstance(context: Context): ClipboardHistoryRepository {
            return instance ?: synchronized(this) {
                instance ?: ClipboardHistoryRepository(context.applicationContext.cacheDir)
                    .also { instance = it }
            }
        }

        internal fun resetForTest() {
            synchronized(this) { instance = null }
        }
    }
}
