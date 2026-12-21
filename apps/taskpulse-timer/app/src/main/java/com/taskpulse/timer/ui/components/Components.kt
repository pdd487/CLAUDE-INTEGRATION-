package com.taskpulse.timer.ui.components

import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.taskpulse.timer.data.model.SourceType
import com.taskpulse.timer.launch.Targets
import com.taskpulse.timer.util.TimeFmt

@Composable
fun SectionHeader(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.SemiBold,
        modifier = modifier.padding(top = 20.dp, bottom = 6.dp)
    )
}

@Composable
fun SwitchRow(title: String, checked: Boolean, onChange: (Boolean) -> Unit, subtitle: String? = null, enabled: Boolean = true) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled) { onChange(!checked) }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}

@Composable
fun SliderRow(title: String, value: Float, range: ClosedFloatingPointRange<Float>, label: String, onChange: (Float) -> Unit, steps: Int = 0) {
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
        Slider(value = value, onValueChange = onChange, valueRange = range, steps = steps)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T> Dropdown(label: String, options: List<T>, selected: T, optionLabel: (T) -> String, onSelect: (T) -> Unit, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = open, onExpandedChange = { open = it }, modifier = modifier) {
        OutlinedTextField(
            value = optionLabel(selected),
            onValueChange = {},
            readOnly = true,
            label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = open) },
            modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth()
        )
        androidx.compose.material3.DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { option ->
                DropdownMenuItem(text = { Text(optionLabel(option)) }, onClick = { onSelect(option); open = false })
            }
        }
    }
}

val PALETTE: List<Int> = listOf(
    0xFF0E7C86, 0xFF0A3D62, 0xFF1E88E5, 0xFF3949AB, 0xFF5E35B1, 0xFF8E24AA,
    0xFFD81B60, 0xFFE53935, 0xFFF4511E, 0xFFFFB300, 0xFFFFC857, 0xFF7CB342,
    0xFF2E7D32, 0xFF00897B, 0xFF37474F, 0xFF212121, 0xFF000000, 0xFFFFFFFF,
).map { it.toInt() }

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ColorPickerRow(title: String, color: Int, onChange: (Int) -> Unit) {
    var hex by remember(color) { mutableStateOf("%08X".format(color)) }
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Box(Modifier.size(28.dp).background(Color(color), CircleShape).border(1.dp, MaterialTheme.colorScheme.outline, CircleShape))
        }
        Spacer(Modifier.height(6.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            PALETTE.forEach { c ->
                Box(
                    Modifier
                        .size(30.dp)
                        .background(Color(c), CircleShape)
                        .border(
                            if (c == color) 3.dp else 1.dp,
                            if (c == color) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                            CircleShape
                        )
                        .clickable { onChange(c) }
                )
            }
        }
        OutlinedTextField(
            value = hex,
            onValueChange = { v ->
                hex = v.uppercase().filter { it.isDigit() || it in 'A'..'F' }.take(8)
                if (hex.length == 6) onChange((0xFF000000 or hex.toLong(16)).toInt())
                if (hex.length == 8) onChange(hex.toLong(16).toInt())
            },
            label = { Text("Hex (AARRGGBB)") },
            singleLine = true,
            modifier = Modifier.padding(top = 6.dp).width(200.dp)
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DurationPicker(durationMs: Long, onChange: (Long) -> Unit) {
    var text by remember { mutableStateOf(TimeFmt.compact(durationMs)) }
    Column {
        OutlinedTextField(
            value = text,
            onValueChange = { v -> text = v; TimeFmt.parseDuration(v)?.takeIf { it > 0 }?.let(onChange) },
            label = { Text("Duration") },
            supportingText = { Text("e.g. 25m, 1h30m, 90s, 45:00 — currently ${TimeFmt.human(durationMs)}") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(5, 10, 15, 25, 30, 45, 60, 90).forEach { m ->
                FilterChip(
                    selected = durationMs == m * 60_000L,
                    onClick = { text = TimeFmt.compact(m * 60_000L); onChange(m * 60_000L) },
                    label = { Text(if (m < 60) "${m}m" else TimeFmt.compact(m * 60_000L)) }
                )
            }
        }
    }
}

data class AppEntry(val label: String, val packageName: String)

@Composable
fun AppPickerDialog(onPick: (AppEntry) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val apps = remember {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        pm.queryIntentActivities(intent, PackageManager.MATCH_ALL)
            .map { AppEntry(it.loadLabel(pm).toString(), it.activityInfo.packageName) }
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase() }
    }
    var query by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        title = { Text("Pick an app") },
        text = {
            Column {
                OutlinedTextField(query, { query = it }, label = { Text("Search") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    items(apps.filter { query.isBlank() || it.label.contains(query, true) || it.packageName.contains(query, true) }) { app ->
                        ListItem(
                            headlineContent = { Text(app.label) },
                            supportingContent = { Text(app.packageName, style = MaterialTheme.typography.bodySmall) },
                            modifier = Modifier.clickable { onPick(app) }
                        )
                    }
                }
            }
        }
    )
}

/**
 * Edits a (type, value, label) source. App → launcher app picker; File/Note → SAF document picker
 * with a persisted read grant; others → text.
 */
@Composable
fun SourceEditor(
    type: SourceType,
    value: String,
    label: String,
    onChange: (SourceType, String, String) -> Unit,
) {
    val context = LocalContext.current
    var showApps by remember { mutableStateOf(false) }
    val docPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val name = uri.lastPathSegment?.substringAfterLast('/')?.substringAfterLast(':') ?: "File"
            onChange(type, uri.toString(), label.ifBlank { name })
        }
    }
    Column(Modifier.fillMaxWidth()) {
        Dropdown("Source type", SourceType.entries, type, { it.label }, { onChange(it, if (it == type) value else "", label) })
        Spacer(Modifier.height(8.dp))
        when (type) {
            SourceType.NONE -> Text("Tapping the title opens the timer itself.", style = MaterialTheme.typography.bodySmall)
            SourceType.APP -> Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (value.isBlank()) "No app chosen" else Targets.displayLabel(context, type, value, label) + "\n" + value,
                    modifier = Modifier.weight(1f)
                )
                OutlinedButton(onClick = { showApps = true }) { Text("Choose app") }
            }
            SourceType.FILE, SourceType.NOTE -> Column {
                OutlinedTextField(
                    value = value,
                    onValueChange = { onChange(type, it, label) },
                    label = { Text(if (type == SourceType.NOTE) "Note URI (content://, obsidian://…)" else "File URI") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedButton(onClick = { docPicker.launch(arrayOf("*/*")) }, modifier = Modifier.padding(top = 6.dp)) {
                    Text("Pick ${if (type == SourceType.NOTE) "note" else "file"}…")
                }
            }
            SourceType.URL -> OutlinedTextField(value, { onChange(type, it, label) }, label = { Text("URL or deep link") },
                singleLine = true, modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
            SourceType.PHONE -> OutlinedTextField(value, { onChange(type, it, label) }, label = { Text("Phone number") },
                singleLine = true, modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone))
            SourceType.MAPS -> OutlinedTextField(value, { onChange(type, it, label) }, label = { Text("Address, place or geo: URI") },
                singleLine = true, modifier = Modifier.fillMaxWidth())
        }
        if (type != SourceType.NONE) {
            OutlinedTextField(label, { onChange(type, value, it) }, label = { Text("Display label (optional)") },
                singleLine = true, modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
        }
    }
    if (showApps) {
        AppPickerDialog(
            onPick = { app -> onChange(SourceType.APP, app.packageName, label.ifBlank { app.label }); showApps = false },
            onDismiss = { showApps = false }
        )
    }
}
