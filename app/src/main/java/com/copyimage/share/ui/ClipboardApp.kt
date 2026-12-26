package com.copyimage.share.ui

import android.content.ActivityNotFoundException
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickMultipleVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.copyimage.share.R
import kotlinx.coroutines.flow.collectLatest

private enum class Page(val label: String, val icon: ImageVector) {
    HISTORY("Clipboard", Icons.Outlined.PhotoLibrary),
    PASTE("Paste Test", Icons.Outlined.ContentPaste),
    SETTINGS("Settings", Icons.Outlined.Settings)
}

@Composable
internal fun ClipboardApp(model: ClipboardViewModel) {
    val background = colorResource(R.color.launcher_background)
    val accent = colorResource(R.color.launcher_accent)
    val palette = if (isSystemInDarkTheme()) darkColorScheme(
        primary = accent, onPrimary = Color(0xFF002F6B),
        primaryContainer = Color(0xFF183C72), onPrimaryContainer = Color(0xFFDCE8FF),
        secondaryContainer = Color(0xFF243F6A), onSecondaryContainer = Color(0xFFDCE8FF),
        tertiaryContainer = Color(0xFF103D36), onTertiaryContainer = Color(0xFF9BE7CD),
        surface = Color(0xFF1A202C), onSurface = Color(0xFFE9EFFB),
        surfaceVariant = Color(0xFF283244), onSurfaceVariant = Color(0xFFBBC6DA),
        outlineVariant = Color(0xFF354055), background = background
    ) else lightColorScheme(
        primary = accent, onPrimary = Color.White,
        primaryContainer = Color(0xFFDCEAFF), onPrimaryContainer = Color(0xFF103D80),
        secondaryContainer = Color(0xFFDCEAFF), onSecondaryContainer = Color(0xFF103D80),
        tertiaryContainer = Color(0xFFD9F5EB), onTertiaryContainer = Color(0xFF096447),
        surface = Color.White, onSurface = Color(0xFF142039),
        surfaceVariant = Color(0xFFEAF0FA), onSurfaceVariant = Color(0xFF53617A),
        outlineVariant = Color(0xFFDBE2EE), background = background
    )
    MaterialTheme(colorScheme = palette) {
        Surface(color = background, modifier = Modifier.fillMaxSize()) {
            BoxWithConstraints(Modifier.safeDrawingPadding()) {
                AppContent(model, wide = maxWidth >= 600.dp)
            }
        }
    }
}

@Composable
private fun AppContent(model: ClipboardViewModel, wide: Boolean) {
    var current by rememberSaveable { mutableStateOf(Page.HISTORY) }
    var pinned by rememberSaveable { mutableStateOf(false) }
    val entries by model.entries.collectAsStateWithLifecycle()
    val settings by model.settings.collectAsStateWithLifecycle()
    val busy by model.busy.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val picker = rememberLauncherForActivityResult(PickMultipleVisualMedia(ClipboardViewModel.MAX_PICK)) {
        if (it.isNotEmpty()) pinned = false
        model.pick(it)
    }
    val pickPhoto = {
        model.trace("ui_pick_photo")
        try {
            picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))
        } catch (_: ActivityNotFoundException) {
            model.notifyUser("No photo picker available. Share a photo from your gallery instead.")
        }
    }
    LaunchedEffect(model) {
        model.messages.collectLatest { snackbar.showSnackbar(it) }
    }
    BackHandler(current != Page.HISTORY || pinned) {
        if (current == Page.HISTORY) pinned = false else current = Page.HISTORY
    }

    val noInsets = WindowInsets(0)
    Row {
        if (wide) {
            NavigationRail(windowInsets = noInsets, modifier = Modifier.verticalScroll(rememberScrollState())) {
                Page.entries.forEach { page ->
                    NavigationRailItem(
                        selected = page == current, onClick = { current = page },
                        icon = { Icon(page.icon, null) }, label = { Text(page.label) }
                    )
                }
            }
        }
        Scaffold(
            modifier = Modifier.weight(1f),
            contentWindowInsets = noInsets,
            snackbarHost = { SnackbarHost(snackbar) },
            bottomBar = {
                if (!wide) NavigationBar(windowInsets = noInsets, containerColor = MaterialTheme.colorScheme.surface) {
                    Page.entries.forEach { page ->
                        NavigationBarItem(
                            selected = page == current, onClick = { current = page },
                            icon = { Icon(page.icon, null) }, label = { Text(page.label) }
                        )
                    }
                }
            }
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
                when (current) {
                    Page.HISTORY -> ClipboardScreen(entries, pinned, { pinned = it }, pickPhoto, busy, model)
                    Page.PASTE -> PasteScreen(model, busy)
                    Page.SETTINGS -> SettingsScreen(settings, entries, model)
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
internal fun PageColumn(
    title: String,
    scroll: ScrollState = rememberScrollState(),
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        Modifier.widthIn(max = 620.dp).fillMaxSize().verticalScroll(scroll).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        PageTitle(title)
        content()
    }
}

@Composable
internal fun PageTitle(title: String) {
    Text(title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onSurface)
}

@Composable
internal fun Panel(content: @Composable ColumnScope.() -> Unit) {
    Surface(shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}

@Composable
internal fun Heading(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
}

@Composable
internal fun Detail(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun ConfirmRemoval(title: String, message: String, confirm: String, close: () -> Unit, remove: () -> Unit) {
    AlertDialog(
        onDismissRequest = close, title = { Text(title) }, text = { Text(message) },
        dismissButton = { TextButton(onClick = close) { Text("Cancel") } },
        confirmButton = {
            TextButton(onClick = { close(); remove() }) { Text(confirm, color = MaterialTheme.colorScheme.error) }
        }
    )
}
