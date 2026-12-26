package com.copyimage.share.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.view.Gravity
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.widget.EditText
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.ContentInfoCompat
import androidx.core.view.ViewCompat
import androidx.core.view.inputmethod.EditorInfoCompat
import androidx.core.view.inputmethod.InputConnectionCompat
import coil.compose.AsyncImage
import com.copyimage.share.clipboard.ImageClipboardFileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Hold the IME payload while previewing. It carries the temporary read permission.
private class Paste(val uri: Uri?, val grant: ContentInfoCompat?)
internal data class ImageInfo(val mime: String, val width: Int, val height: Int)

internal fun ClipData.firstContentUri(): Uri? =
    (0 until itemCount).firstNotNullOfOrNull { index ->
        getItemAt(index).uri?.takeIf { it.scheme == "content" }
    }

internal fun readImageInfo(context: Context, uri: Uri): ImageInfo? {
    if (uri.scheme != "content") return null
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    return try {
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
        if (options.outWidth <= 0 || options.outHeight <= 0) return null
        ImageInfo(options.outMimeType ?: return null, options.outWidth, options.outHeight)
    } catch (_: Exception) {
        null
    }
}

@Composable
internal fun PasteScreen(model: ClipboardViewModel, busy: Boolean) {
    val context = LocalContext.current
    val keyboard = LocalSoftwareKeyboardController.current
    var paste by remember { mutableStateOf<Paste?>(null) }
    val receive: (Uri?, ContentInfoCompat?) -> Unit = { uri, grant ->
        model.trace("ui_paste_test")
        keyboard?.hide()
        paste = Paste(uri, grant)
    }
    val scroll = rememberScrollState()
    PageColumn("Paste Test", scroll) {
        Panel {
            Heading("Check the clipboard")
            Detail("Copy an image, then tap below to preview it. Khaznah only checks when you ask.")
            Button(onClick = {
                val clip = runCatching { context.getSystemService(ClipboardManager::class.java)?.primaryClip }.getOrNull()
                receive(clip?.firstContentUri(), null)
            }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Icon(Icons.Outlined.ContentPaste, null, Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("Read Current Clipboard")
            }
        }
        Panel {
            Heading("Paste from your keyboard")
            Detail("Tap the box and choose an image from Gboard or Samsung Keyboard, or touch and hold to paste.")
            val colors = MaterialTheme.colorScheme
            val latestReceive by rememberUpdatedState(receive)
            Surface(shape = RoundedCornerShape(14.dp), color = colors.surfaceVariant) {
                AndroidView(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 104.dp).padding(14.dp),
                    factory = { ctx ->
                        ImageEditText(ctx).apply {
                            hint = "Paste an image here"
                            background = null
                            gravity = Gravity.TOP or Gravity.START
                            maxLines = 4
                            ViewCompat.setOnReceiveContentListener(this, arrayOf("image/*")) { _, payload ->
                                val uri = payload.clip.firstContentUri()
                                if (uri == null) payload else {
                                    latestReceive(uri, payload)
                                    null
                                }
                            }
                        }
                    },
                    update = {
                        it.setTextColor(colors.onSurface.toArgb())
                        it.setHintTextColor(colors.onSurfaceVariant.toArgb())
                    }
                )
            }
        }
        paste?.let { request ->
            key(request) {
                LaunchedEffect(scroll.maxValue) {
                    scroll.animateScrollTo(scroll.maxValue)
                }
                Panel {
                    val uri = request.uri
                    if (uri == null) {
                        Detail("No image found. Copy a photo and try again.")
                    } else {
                        var info by remember { mutableStateOf<ImageInfo?>(null) }
                        var loading by remember { mutableStateOf(true) }
                        LaunchedEffect(uri) {
                            info = withContext(Dispatchers.IO) { readImageInfo(context, uri) }
                            loading = false
                        }
                        val image = info
                        when {
                            loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
                            image == null -> Detail("Can’t open this image. Try copying it again.")
                            else -> {
                                Heading("Image received")
                                Detail("${image.mime}  ·  ${image.width}×${image.height} px")
                                AsyncImage(uri, "Pasted image", Modifier.fillMaxWidth().height(180.dp))
                                if (uri.authority != ImageClipboardFileProvider.authority(context)) {
                                    Detail("Save a copy in history and replace the current clipboard image with it.")
                                    FilledTonalButton(onClick = { model.savePaste(uri) }, enabled = !busy) {
                                        Text("Save & copy")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// Plain EditText handles receive-content natively starting at API 31.
internal class ImageEditText(context: Context) : EditText(context) {
    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection? {
        val connection = super.onCreateInputConnection(outAttrs) ?: return null
        if (Build.VERSION.SDK_INT >= 31) return connection
        EditorInfoCompat.setContentMimeTypes(outAttrs, arrayOf("image/*"))
        return InputConnectionCompat.createWrapper(this, connection, outAttrs)
    }

    override fun onTextContextMenuItem(id: Int): Boolean {
        if (Build.VERSION.SDK_INT < 31 && id == android.R.id.paste) {
            val clip = context.getSystemService(ClipboardManager::class.java)?.primaryClip
            if (clip?.firstContentUri() != null) {
                val payload = ContentInfoCompat.Builder(clip, ContentInfoCompat.SOURCE_CLIPBOARD).build()
                if (ViewCompat.performReceiveContent(this, payload) == null) return true
            }
        }
        return super.onTextContextMenuItem(id)
    }
}
