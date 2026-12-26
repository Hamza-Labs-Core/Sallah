package com.copyimage.share.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.copyimage.share.history.ClipHistoryEntry
import com.copyimage.share.settings.CopySettings
import com.copyimage.share.settings.OutputFormatMode

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SettingsScreen(settings: CopySettings, entries: List<ClipHistoryEntry>, model: ClipboardViewModel) {
    var clearAll by rememberSaveable { mutableStateOf<Boolean?>(null) }
    PageColumn("Settings & Guide") {
        Panel {
            Heading("Output format")
            Column(Modifier.selectableGroup()) {
                OutputFormatMode.entries.forEach { mode ->
                    val selected = settings.outputFormatMode == mode
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .selectable(selected, role = Role.RadioButton, onClick = {
                            model.changeSettings { it.copy(outputFormatMode = mode) }
                        }), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected, onClick = null)
                        Spacer(Modifier.width(12.dp))
                        Text(if (mode == OutputFormatMode.SMART) "Smart (recommended)" else "Always PNG")
                    }
                }
            }
            Detail("Smart keeps compatible files in their original format. GIFs stay animated in either mode.")
            HorizontalDivider()
            Row(Modifier.fillMaxWidth().toggleable(settings.stripExifMetadata, role = Role.Switch, onValueChange = { value ->
                model.changeSettings { it.copy(stripExifMetadata = value) }
            }), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f)) {
                    Heading("Strip EXIF metadata")
                    Detail("Remove GPS location and camera details from JPEG copies.")
                }
                Switch(settings.stripExifMetadata, onCheckedChange = null)
            }
            HorizontalDivider()
            Heading("Max image resolution")
            Options(listOf(1280, 2048, 2560, 4096), settings.maxDimensionPx, " px") { value ->
                model.changeSettings { it.copy(maxDimensionPx = value) }
            }
            Detail("Applies to the longest side when converting images.")
        }
        Panel {
            Heading("History limit")
            Options(listOf(10, 20, 50), settings.maxHistoryEntries, "") { value ->
                model.changeSettings { it.copy(maxHistoryEntries = value) }
            }
            Detail("The limit applies to unpinned images on your next copy. Pinned images are never automatically removed by Khaznah.")
            HorizontalDivider()
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = { clearAll = false }, enabled = entries.any { !it.isPinned }) {
                    Text("Clear unpinned")
                }
                TextButton(onClick = { clearAll = true }, enabled = entries.isNotEmpty(),
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                    Text("Clear all")
                }
            }
        }
        Panel {
            Heading("How to pin in the Share menu")
            Detail("1.  Open a photo in your gallery and tap Share.")
            Detail("2.  Expand the app list and touch and hold Copy Image.")
            Detail("3.  Tap Pin to keep it near the top. If Pin is missing, try the system Share menu on the unfolded screen.")
        }
        Surface(shape = RoundedCornerShape(22.dp), color = MaterialTheme.colorScheme.tertiaryContainer,
            contentColor = MaterialTheme.colorScheme.onTertiaryContainer) {
            Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Outlined.Lock, null)
                Heading("100% offline · Zero data collected")
                Text("Images and diagnostic logs stay on this device. Android can clear cached images. Apps you paste into receive the image.",
                    style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
    clearAll?.let { all ->
        ConfirmRemoval(
            if (all) "Clear all history?" else "Clear unpinned images?",
            if (all) "All saved copies, including pinned images, will be deleted. This can’t be undone."
            else "Unpinned copies will be deleted. Your pinned images will stay in history.",
            if (all) "Clear all" else "Clear unpinned", { clearAll = null }, { model.clear(all) }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Options(values: List<Int>, selected: Int, suffix: String, choose: (Int) -> Unit) {
    FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        values.forEach { value ->
            FilterChip(selected = selected == value, onClick = { choose(value) }, label = { Text("$value$suffix") })
        }
    }
}
