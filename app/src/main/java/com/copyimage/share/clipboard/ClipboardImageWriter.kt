package com.copyimage.share.clipboard

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import com.copyimage.share.R
import com.copyimage.share.image.NormalizedImage
import com.copyimage.share.logging.TraceLogger

data class ClipboardWriteResult(
    val uris: List<Uri>,
    val mimeTypes: List<String>
)

class ClipboardImageWriter(
    private val context: Context,
    private val logger: TraceLogger
) {
    fun writeImagesToClipboard(traceId: String, images: List<NormalizedImage>): ClipboardWriteResult {
        require(images.isNotEmpty()) { "Cannot write empty image list to clipboard" }

        return logger.traceSpan(traceId, "clipboard_write", mapOf("imageCount" to images.size)) {
            val uris = images.map { image ->
                ImageClipboardFileProvider.getUriForFile(context, image.file)
            }

            // Build ClipDescription with explicit, verified image MIME types (never octet-stream)
            val explicitMimes = images.map { it.format.mimeType }.distinct().toTypedArray()
            val label = context.getString(R.string.clip_label)
            val description = ClipDescription(label, explicitMimes)
            val clipData = ClipData(description, ClipData.Item(uris.first()))
            for (extraUri in uris.drop(1)) {
                clipData.addItem(ClipData.Item(extraUri))
            }

            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(clipData)

            val mimeTypes = (0 until clipData.description.mimeTypeCount).map { idx ->
                clipData.description.getMimeType(idx)
            }

            logger.info(
                traceId,
                "clipboard_set_primary",
                mapOf("uris" to uris.size, "mimes" to mimeTypes.joinToString(","))
            )

            ClipboardWriteResult(uris = uris, mimeTypes = mimeTypes)
        }
    }
}
