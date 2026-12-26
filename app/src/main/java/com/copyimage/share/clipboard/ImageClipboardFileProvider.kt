package com.copyimage.share.clipboard

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import com.copyimage.share.cache.ClipboardCacheManager
import java.io.File
import java.io.FileNotFoundException

/**
 * Strict, read-only ContentProvider serving normalized images inside
 * `cacheDir/clipboard_images/`.
 *
 * Guarantees deterministic image MIME types (`image/png`, `image/jpeg`, `image/gif`)
 * for keyboards (Gboard, Samsung Keyboard) and messaging apps, enforces flat filename
 * containment against path traversal, and works consistently across Android 8-16 and
 * Windows/Linux JVM Robolectric tests.
 */
class ImageClipboardFileProvider : ContentProvider() {

    override fun onCreate(): Boolean = true

    override fun getType(uri: Uri): String {
        val ext = uri.lastPathSegment?.substringAfterLast('.', "")?.lowercase()
        return when (ext) {
            "png" -> "image/png"
            "jpg", "jpeg" -> "image/jpeg"
            "gif" -> "image/gif"
            "webp" -> "image/webp"
            else -> "application/octet-stream"
        }
    }

    override fun getStreamTypes(uri: Uri, mimeTypeFilter: String): Array<String> {
        return arrayOf(getType(uri))
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?
    ): Cursor {
        val file = resolveSafeFile(uri)
        val cols = projection ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        val cursor = MatrixCursor(cols, 1)
        val row = Array<Any?>(cols.size) { idx ->
            when (cols[idx]) {
                OpenableColumns.DISPLAY_NAME -> file.name
                OpenableColumns.SIZE -> file.length()
                else -> null
            }
        }
        cursor.addRow(row)
        return cursor
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") {
            throw SecurityException("Read-only provider: unsupported mode '$mode'")
        }
        val file = resolveSafeFile(uri)
        if (!file.exists() || !file.isFile) {
            throw FileNotFoundException("Clipboard image not found: ${file.name}")
        }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? {
        throw UnsupportedOperationException("Read-only provider")
    }

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int {
        throw UnsupportedOperationException("Read-only provider")
    }

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?
    ): Int {
        throw UnsupportedOperationException("Read-only provider")
    }

    private fun resolveSafeFile(uri: Uri): File {
        val ctx = context ?: throw IllegalStateException("Provider context unavailable")
        val segments = uri.pathSegments
        if (segments.size != 2 || segments[0] != PATH_PREFIX) {
            throw SecurityException("Invalid clipboard image URI: $uri")
        }
        val fileName = segments[1]
        if (!SAFE_FILENAME_REGEX.matches(fileName) || fileName.contains("..")) {
            throw SecurityException("Unsafe clipboard filename: $fileName")
        }
        val rootDir = File(ctx.cacheDir, ClipboardCacheManager.SUBDIR_NAME).canonicalFile
        val target = File(rootDir, fileName).canonicalFile
        if (target.parentFile != rootDir) {
            throw SecurityException("Resolved path jumped outside clipboard cache root")
        }
        return target
    }

    companion object {
        const val PATH_PREFIX = "clipboard_images"
        private val SAFE_FILENAME_REGEX = Regex("^[A-Za-z0-9._-]+$")

        fun authority(context: Context): String = "${context.packageName}.fileprovider"

        fun getUriForFile(context: Context, file: File): Uri {
            val rootDir = File(context.cacheDir, ClipboardCacheManager.SUBDIR_NAME).canonicalFile
            val canonical = file.canonicalFile
            require(canonical.parentFile == rootDir) {
                "File must reside inside ${rootDir.path}, got ${canonical.path}"
            }
            require(SAFE_FILENAME_REGEX.matches(canonical.name)) {
                "Unsafe clipboard filename: ${canonical.name}"
            }
            return Uri.Builder()
                .scheme("content")
                .authority(authority(context))
                .appendPath(PATH_PREFIX)
                .appendPath(canonical.name)
                .build()
        }
    }
}
