package com.copyimage.share.cache

import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

/**
 * Persists copied images atomically inside `cacheDir/clipboard_images/` while keeping
 * the most recent [maxEntries] files alive so keyboard clipboard histories (Gboard,
 * Samsung Keyboard, etc.) never hit broken URIs when pasting later.
 */
class ClipboardCacheManager(
    cacheRootDir: File,
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES
) {
    private val imagesDir = File(cacheRootDir, SUBDIR_NAME)
    private val sequence = AtomicInteger(0)

    fun saveBytesAtomic(
        bytes: ByteArray,
        extension: String,
        nowMs: Long = System.currentTimeMillis(),
        protectedFileNames: Set<String> = emptySet()
    ): File {
        if (!imagesDir.exists() && !imagesDir.mkdirs()) {
            throw IOException("Failed to create clipboard cache dir: ${imagesDir.absolutePath}")
        }

        val cleanExt = extension.lowercase().trimStart('.').ifEmpty { "png" }
        val seq = sequence.incrementAndGet()
        val finalName = "clip_${nowMs}_${seq}.$cleanExt"
        val tmpFile = File(imagesDir, "$finalName.tmp")
        val targetFile = File(imagesDir, finalName)

        try {
            tmpFile.outputStream().use { out ->
                out.write(bytes)
                out.flush()
            }
            if (!tmpFile.renameTo(targetFile)) {
                tmpFile.copyTo(targetFile, overwrite = true)
                tmpFile.delete()
            }
            targetFile.setLastModified(nowMs)
        } catch (t: Throwable) {
            tmpFile.delete()
            throw t
        }

        pruneOldEntries(protectedFileNames)
        return targetFile
    }

    fun listCachedFiles(): List<File> {
        val files = imagesDir.listFiles() ?: return emptyList()
        return files
            .filter { it.isFile && !it.name.endsWith(".tmp") && !it.name.endsWith(".json") && !it.name.endsWith(".tsv") }
            .sortedWith(compareByDescending<File> { it.lastModified() }.thenByDescending { it.name })
    }

    fun pruneOldEntries(protectedFileNames: Set<String> = emptySet()): Int {
        val all = imagesDir.listFiles() ?: return 0
        var deleted = 0

        // Clean up any abandoned .tmp files
        all.filter { it.isFile && it.name.endsWith(".tmp") }.forEach {
            if (it.delete()) deleted++
        }

        val unpinned = listCachedFiles().filterNot { it.name in protectedFileNames }
        if (unpinned.size > maxEntries) {
            unpinned.drop(maxEntries).forEach { stale ->
                if (stale.delete()) deleted++
            }
        }
        return deleted
    }

    companion object {
        const val SUBDIR_NAME = "clipboard_images"
        const val DEFAULT_MAX_ENTRIES = 10
    }
}
