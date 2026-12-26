package com.copyimage.share.intent

import android.content.Intent
import android.net.Uri
import androidx.core.content.IntentCompat

object ShareIntentParser {

    fun extractImageUris(intent: Intent?): List<Uri> {
        if (intent == null) return emptyList()
        val result = LinkedHashSet<Uri>()

        when (intent.action) {
            Intent.ACTION_SEND -> {
                val streamUri = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                if (streamUri != null) {
                    result.add(streamUri)
                }
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                val streamUris = IntentCompat.getParcelableArrayListExtra(
                    intent,
                    Intent.EXTRA_STREAM,
                    Uri::class.java
                )
                if (!streamUris.isNullOrEmpty()) {
                    result.addAll(streamUris)
                }
            }
        }

        // Some sharing apps populate ClipData instead of (or in addition to) EXTRA_STREAM
        if (result.isEmpty()) {
            val clipData = intent.clipData
            if (clipData != null) {
                for (i in 0 until clipData.itemCount) {
                    clipData.getItemAt(i)?.uri?.let { result.add(it) }
                }
            }
        }

        return result.toList()
    }
}
