package com.copyimage.share

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.copyimage.share.clipboard.ImageClipboardFileProvider
import com.copyimage.share.history.ClipboardHistoryRepository
import com.copyimage.share.intent.ShareIntentParser
import com.copyimage.share.logging.FileTraceLogger
import com.copyimage.share.settings.CopySettingsStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ShareCopyIntegrationTest {

    @Before
    fun resetStaticCaches() {
        FileTraceLogger.resetForTest()
        ClipboardHistoryRepository.resetForTest()
        CopySettingsStore.resetForTest()
    }

    @Test
    fun `extracts single URI from ACTION_SEND EXTRA_STREAM and falls back to ClipData`() {
        val uri1 = Uri.parse("content://com.example.photos/img/1")
        val intentWithExtra = Intent(Intent.ACTION_SEND).apply {
            type = "image/jpeg"
            putExtra(Intent.EXTRA_STREAM, uri1)
        }
        assertEquals(listOf(uri1), ShareIntentParser.extractImageUris(intentWithExtra))

        val uri2 = Uri.parse("content://com.example.photos/img/2")
        val intentWithClipOnly = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            clipData = ClipData.newRawUri("img", uri2)
        }
        assertEquals(listOf(uri2), ShareIntentParser.extractImageUris(intentWithClipOnly))
    }

    @Test
    fun `extracts and deduplicates URIs from ACTION_SEND_MULTIPLE`() {
        val uri1 = Uri.parse("content://com.example.photos/img/1")
        val uri2 = Uri.parse("content://com.example.photos/img/2")
        val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "image/*"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, arrayListOf(uri1, uri2, uri1))
        }
        assertEquals(listOf(uri1, uri2), ShareIntentParser.extractImageUris(intent))
    }

    @Test
    fun `ShareCopyActivity copies shared PNG into FileProvider URI on system clipboard and logs trace`() {
        val context = ApplicationProvider.getApplicationContext<Context>()

        // Prepare a genuine 1x1 PNG file exposed via our FileProvider as the incoming shared source
        val sourceDir = File(context.cacheDir, "clipboard_images").apply { mkdirs() }
        val sourceFile = File(sourceDir, "source_test.png")
        sourceFile.writeBytes(MINIMAL_1X1_PNG)
        val sourceUri = ImageClipboardFileProvider.getUriForFile(context, sourceFile)

        val shareIntent = Intent(context, ShareCopyActivity::class.java).apply {
            action = Intent.ACTION_SEND
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, sourceUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

        val controller = Robolectric.buildActivity(ShareCopyActivity::class.java, shareIntent).setup()
        val activity = controller.get()

        // Wait briefly for coroutine on IO -> Main to finish
        val deadline = System.currentTimeMillis() + 5_000L
        while (!activity.isFinishing && System.currentTimeMillis() < deadline) {
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            Thread.sleep(25)
        }

        assertTrue("Activity should finish immediately after copying", activity.isFinishing)

        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val primaryClip = clipboard.primaryClip
        assertNotNull("Primary clip should be populated", primaryClip)
        assertEquals(1, primaryClip!!.itemCount)

        val copiedUri = primaryClip.getItemAt(0).uri
        assertNotNull("Clip item should hold a content URI", copiedUri)
        assertEquals("content", copiedUri.scheme)
        assertEquals("${context.packageName}.fileprovider", copiedUri.authority)
        assertTrue(
            "Clip MIME type should be image/png, got ${(0 until primaryClip.description.mimeTypeCount).map { primaryClip.description.getMimeType(it) }}",
            primaryClip.description.hasMimeType("image/png")
        )
        assertEquals(
            "ContentResolver.getType() must resolve image/png",
            "image/png",
            context.contentResolver.getType(copiedUri)
        )
        assertTrue(
            "Copied URI must be readable via ContentResolver",
            context.contentResolver.openInputStream(copiedUri)?.use { it.readBytes().isNotEmpty() } == true
        )

        // Verify the trace log file was written
        val logFile = File(context.filesDir, "logs/copy_image_trace.log")
        assertTrue("Expected trace log file at ${logFile.absolutePath}", logFile.exists())
        val logText = logFile.readText()
        assertTrue("Trace log should record clipboard_write.ok", logText.contains("clipboard_write.ok"))
    }

    @Test
    fun `ShareCopyActivity handles ACTION_SEND_MULTIPLE and puts all URIs in ClipData`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val sourceDir = File(context.cacheDir, "clipboard_images").apply { mkdirs() }
        val file1 = File(sourceDir, "multi_1.png").apply { writeBytes(MINIMAL_1X1_PNG) }
        val file2 = File(sourceDir, "multi_2.png").apply { writeBytes(MINIMAL_1X1_PNG) }

        val uri1 = ImageClipboardFileProvider.getUriForFile(context, file1)
        val uri2 = ImageClipboardFileProvider.getUriForFile(context, file2)

        val shareIntent = Intent(context, ShareCopyActivity::class.java).apply {
            action = Intent.ACTION_SEND_MULTIPLE
            type = "image/*"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, arrayListOf(uri1, uri2))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

        val controller = Robolectric.buildActivity(ShareCopyActivity::class.java, shareIntent).setup()
        val activity = controller.get()

        val deadline = System.currentTimeMillis() + 5_000L
        while (!activity.isFinishing && System.currentTimeMillis() < deadline) {
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            Thread.sleep(25)
        }

        assertTrue("Activity should finish after multi-image copy", activity.isFinishing)

        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val primaryClip = clipboard.primaryClip
        assertNotNull(primaryClip)
        assertEquals(2, primaryClip!!.itemCount)
        assertTrue(primaryClip.description.hasMimeType("image/png"))
        assertEquals("image/png", context.contentResolver.getType(primaryClip.getItemAt(0).uri))
        assertEquals("image/png", context.contentResolver.getType(primaryClip.getItemAt(1).uri))
    }

    @Test
    fun `ShareCopyActivity finishes cleanly and logs error when intent has no image URI`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val emptyIntent = Intent(context, ShareCopyActivity::class.java).apply {
            action = Intent.ACTION_SEND
            type = "image/*"
        }

        val controller = Robolectric.buildActivity(ShareCopyActivity::class.java, emptyIntent).setup()
        val activity = controller.get()

        assertTrue("Activity should finish immediately on empty share", activity.isFinishing)

        val logFile = File(context.filesDir, "logs/copy_image_trace.log")
        assertTrue(logFile.exists())
        assertTrue(logFile.readText().contains("op=share_no_uris"))
    }

    companion object {
        // Valid 1x1 transparent PNG
        val MINIMAL_1X1_PNG = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
            0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52,
            0x00, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x01,
            0x08, 0x06, 0x00, 0x00, 0x00, 0x1F, 0x15, 0xC4.toByte(),
            0x89.toByte(), 0x00, 0x00, 0x00, 0x0A, 0x49, 0x44, 0x41,
            0x54, 0x78, 0x9C.toByte(), 0x63, 0x00, 0x01, 0x00, 0x00,
            0x05, 0x00, 0x01, 0x0D, 0x0A, 0x2D, 0xB4.toByte(), 0x00,
            0x00, 0x00, 0x00, 0x49, 0x45, 0x4E, 0x44, 0xAE.toByte(),
            0x42, 0x60, 0x82.toByte()
        )
    }
}
