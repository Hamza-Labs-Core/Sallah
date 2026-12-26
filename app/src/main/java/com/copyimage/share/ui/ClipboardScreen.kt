package com.copyimage.share.ui

import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Landscape
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.copyimage.share.history.ClipHistoryEntry

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ClipboardScreen(
    entries: List<ClipHistoryEntry>,
    pinned: Boolean,
    filter: (Boolean) -> Unit,
    pick: () -> Unit,
    busy: Boolean,
    model: ClipboardViewModel
) {
    val pins = entries.filter { it.isPinned }
    val visible = if (pinned) pins else entries
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }
    val state = rememberLazyGridState()
    LaunchedEffect(pinned) { state.scrollToItem(0) }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(156.dp), state = state,
        modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Column(Modifier.padding(end = 8.dp)) {
                    PageTitle("Khaznah")
                    Spacer(Modifier.height(6.dp))
                    val colors = MaterialTheme.colorScheme
                    Surface(shape = CircleShape, color = colors.tertiaryContainer, contentColor = colors.onTertiaryContainer) {
                        Row(Modifier.padding(horizontal = 10.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.Lock, null, Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Offline · Private", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
                FilledTonalButton(onClick = pick, enabled = !busy, modifier = Modifier.align(Alignment.CenterVertically)) {
                    Icon(Icons.Outlined.AddPhotoAlternate, null, Modifier.size(19.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Pick Photo")
                }
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FilterChip(selected = !pinned, onClick = { filter(false) }, label = { Text("All  ${entries.size}") })
                FilterChip(selected = pinned, onClick = { filter(true) },
                    leadingIcon = { Icon(Icons.Outlined.PushPin, null, Modifier.size(17.dp)) },
                    label = { Text("Pinned  ${pins.size}") })
            }
        }
        if (visible.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                    EmptyHistory(pinned, busy, pick) { filter(false) }
                }
            }
        }
        items(visible, key = { it.id }) { entry ->
            ImageCard(entry, busy, { model.recopy(entry) }, { model.togglePin(entry) }, { deleting = entry.id })
        }
    }
    entries.firstOrNull { it.id == deleting }?.let { entry ->
        ConfirmRemoval(
            if (entry.isPinned) "Delete pinned image?" else "Delete image?",
            "This removes the saved copy from history. The original photo stays in your gallery.",
            "Delete", { deleting = null }, { model.delete(entry) }
        )
    }
}

@Composable
private fun EmptyHistory(pinned: Boolean, busy: Boolean, pick: () -> Unit, showAll: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.widthIn(max = 460.dp).fillMaxWidth().padding(vertical = 24.dp, horizontal = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Box(Modifier.size(144.dp, 116.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.offset(x = (-10).dp).rotate(-13f).size(94.dp, 82.dp)
                .background(colors.primaryContainer, RoundedCornerShape(18.dp)))
            Box(Modifier.offset(x = 10.dp).rotate(9f).size(94.dp, 82.dp)
                .background(colors.primary, RoundedCornerShape(18.dp)), contentAlignment = Alignment.Center) {
                Icon(if (pinned) Icons.Filled.PushPin else Icons.Filled.Landscape,
                    null, Modifier.size(56.dp), tint = colors.onPrimary)
                if (!pinned) Box(Modifier.offset(19.dp, (-19).dp).size(11.dp).background(colors.onPrimary, CircleShape))
            }
        }
        Text(if (pinned) "No pinned images" else "Your clipboard is empty",
            style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Text(
            if (pinned) "Tap the pin on an image to keep it at the top of your history."
            else "Open a photo in your gallery and tap Share.\nChoose Copy Image to copy it here.",
            color = colors.onSurfaceVariant, textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyLarge
        )
        if (pinned) OutlinedButton(onClick = showAll) { Text("Show all images") }
        else Button(onClick = pick, enabled = !busy, modifier = Modifier.heightIn(min = 48.dp)) {
            Icon(Icons.Outlined.AddPhotoAlternate, null, Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text("Pick a Photo")
        }
    }
}

@Composable
private fun ImageCard(entry: ClipHistoryEntry, busy: Boolean, copy: () -> Unit, pin: () -> Unit, delete: () -> Unit) {
    val format = if (entry.formatName == "JPEG") "JPG" else entry.formatName
    val size = Formatter.formatShortFileSize(LocalContext.current, entry.sizeBytes)
    val dimensions = if (entry.width > 0 && entry.height > 0) "${entry.width}×${entry.height} · " else ""
    val colors = MaterialTheme.colorScheme
    Surface(shape = RoundedCornerShape(20.dp)) {
        Column {
            Box(Modifier.fillMaxWidth().aspectRatio(1.3f).background(colors.surfaceVariant)) {
                AsyncImage(
                    model = entry.file(), contentDescription = "$format image from ${entry.sourceLabel}",
                    contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize()
                )
                Surface(Modifier.padding(10.dp), color = Color.Black.copy(alpha = .68f), shape = RoundedCornerShape(8.dp)) {
                    Text(format, Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelSmall, color = Color.White)
                }
                IconToggleButton(checked = entry.isPinned, onCheckedChange = { pin() },
                    modifier = Modifier.align(Alignment.TopEnd)) {
                    Box(Modifier.size(34.dp).background(if (entry.isPinned) colors.primary else colors.surface, CircleShape),
                        contentAlignment = Alignment.Center) {
                        Icon(if (entry.isPinned) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                            if (entry.isPinned) "Unpin image" else "Pin image", Modifier.size(19.dp),
                            tint = if (entry.isPinned) colors.onPrimary else colors.onSurface)
                    }
                }
            }
            Column(Modifier.padding(start = 12.dp, end = 10.dp, top = 10.dp)) {
                Text(entry.sourceLabel, style = MaterialTheme.typography.labelLarge)
                Text("$dimensions$size", color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
            Row(Modifier.padding(start = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = copy, enabled = !busy, modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 2.dp)) {
                    Icon(Icons.Outlined.ContentCopy, null, Modifier.size(17.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("Re-Copy")
                }
                IconButton(onClick = delete) {
                    Icon(Icons.Outlined.DeleteOutline, "Delete image", tint = colors.onSurfaceVariant)
                }
            }
        }
    }
}
