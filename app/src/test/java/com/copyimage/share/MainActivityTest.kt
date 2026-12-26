package com.copyimage.share

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputContentInfo
import androidx.core.view.ViewCompat
import androidx.core.view.inputmethod.EditorInfoCompat
import androidx.test.core.app.ApplicationProvider
import com.copyimage.share.clipboard.ImageClipboardFileProvider
import com.copyimage.share.history.ClipboardHistoryRepository
import com.copyimage.share.logging.FileTraceLogger
import com.copyimage.share.settings.CopySettingsStore
import com.copyimage.share.ui.ImageEditText
import com.copyimage.share.ui.ImageInfo
import com.copyimage.share.ui.firstContentUri
import com.copyimage.share.ui.readImageInfo
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class MainActivityTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()

    @Before
    fun reset() {
        FileTraceLogger.resetForTest()
        ClipboardHistoryRepository.resetForTest()
        CopySettingsStore.resetForTest()
    }

    @Test
    fun launcherResolvesStartsAndTracesOpen() {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            .setPackage(context.packageName)
        val activityInfo = context.packageManager.queryIntentActivities(intent, 0).single().activityInfo
        assertEquals(MainActivity::class.java.name, activityInfo.name)
        assertTrue(activityInfo.exported)
        val controller = Robolectric.buildActivity(MainActivity::class.java, intent).setup()
        try {
            ShadowLooper.idleMainLooper()
            assertFalse(controller.get().isFinishing)
            assertTrue(controller.get().window.decorView.isShown)
            val log = File(context.filesDir, FileTraceLogger.DEFAULT_LOG_RELATIVE_PATH)
            val deadline = System.nanoTime() + 5_000_000_000L
            while (System.nanoTime() < deadline && (!log.exists() || !log.readText().contains("op=ui_open"))) {
                Thread.sleep(10)
            }
            assertTrue(log.readText().contains("op=ui_open"))
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    @Config(qualifiers = "w840dp-h480dp-land-night")
    fun opensInWideDarkWindow() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            ShadowLooper.idleMainLooper()
            assertTrue(controller.get().window.decorView.isShown)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    @Config(sdk = [30, 33])
    fun pasteFieldAdvertisesImagesAndRoutesClipboardUri() {
        val file = File(context.cacheDir, "clipboard_images/sample.png")
        file.parentFile!!.mkdirs()
        file.writeBytes(ShareCopyIntegrationTest.MINIMAL_1X1_PNG)
        val uri = ImageClipboardFileProvider.getUriForFile(context, file)
        val field = ImageEditText(context)
        var received: Uri? = null
        ViewCompat.setOnReceiveContentListener(field, arrayOf("image/*")) { _, payload ->
            received = payload.clip.firstContentUri()
            null
        }
        val editor = EditorInfo()
        val connection = requireNotNull(field.onCreateInputConnection(editor))
        assertTrue("image/*" in EditorInfoCompat.getContentMimeTypes(editor))
        val clip = ClipData.newUri(context.contentResolver, "test", uri)
        assertTrue(connection.commitContent(InputContentInfo(uri, clip.description, null), 0, null))
        assertEquals(uri, received)
        received = null
        context.getSystemService(ClipboardManager::class.java)!!.setPrimaryClip(clip)
        assertTrue(field.onTextContextMenuItem(android.R.id.paste))
        assertEquals(uri, received)
        assertEquals(ImageInfo("image/png", 1, 1), readImageInfo(context, uri))
    }

    @Test
    fun ignoresTextAndNonContentUris() {
        assertNull(ClipData.newPlainText("text", "hello").firstContentUri())
        assertNull(ClipData.newRawUri("file", Uri.parse("file:///example.png")).firstContentUri())
    }
}
