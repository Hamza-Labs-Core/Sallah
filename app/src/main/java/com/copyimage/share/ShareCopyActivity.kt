package com.copyimage.share

import android.app.Activity
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import com.copyimage.share.clipboard.CopyPipeline
import com.copyimage.share.intent.ShareIntentParser
import com.copyimage.share.logging.FileTraceLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Headless translucent Activity launched directly from the Android Share Sheet.
 * Normalizes any incoming photo on an IO coroutine, writes a FileProvider-backed
 * content:// URI to the system ClipboardManager, and finishes immediately without
 * disturbing the underlying app or foldable cover/inner screen state.
 */
class ShareCopyActivity : Activity() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        processShareIntent(intent)
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        processShareIntent(intent)
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun processShareIntent(incomingIntent: Intent?) {
        val logger = FileTraceLogger.getInstance(this)
        val traceId = logger.newTraceId()
        val action = incomingIntent?.action
        val declaredMime = incomingIntent?.type

        logger.info(
            traceId,
            "share_received",
            mapOf("action" to action, "mime" to declaredMime, "sdk" to Build.VERSION.SDK_INT)
        )

        val uris = ShareIntentParser.extractImageUris(incomingIntent)
        if (uris.isEmpty()) {
            logger.error(traceId, "share_no_uris", null, mapOf("action" to action))
            Toast.makeText(applicationContext, R.string.toast_copy_failed, Toast.LENGTH_SHORT).show()
            finishSilently()
            return
        }

        val appContext = applicationContext
        val pipeline = CopyPipeline(appContext)

        scope.launch {
            try {
                val entries = pipeline.copyUris(
                    uris = uris,
                    declaredMime = declaredMime,
                    sourceLabel = "Share Menu"
                )

                // Android 13 (API 33+) shows the native system clipboard preview card automatically.
                // Show a concise Toast only on Android 12 and below to avoid double overlays.
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                    val msg = if (entries.size == 1) {
                        getString(R.string.toast_copied_single)
                    } else {
                        getString(R.string.toast_copied_multiple, entries.size)
                    }
                    Toast.makeText(appContext, msg, Toast.LENGTH_SHORT).show()
                }
            } catch (t: Throwable) {
                logger.error(traceId, "share_copy_failed", t, mapOf("uriCount" to uris.size))
                Toast.makeText(appContext, R.string.toast_copy_failed, Toast.LENGTH_SHORT).show()
            } finally {
                finishSilently()
            }
        }
    }

    private fun finishSilently() {
        if (!isFinishing) {
            finish()
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
        }
    }
}
