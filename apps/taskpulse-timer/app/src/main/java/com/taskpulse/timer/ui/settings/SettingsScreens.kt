package com.taskpulse.timer.ui.settings

import android.Manifest
import android.app.Application
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.documentfile.provider.DocumentFile
import com.taskpulse.timer.data.model.AiTarget
import com.taskpulse.timer.data.model.OutsourceMode
import com.taskpulse.timer.data.model.ThemeMode
import com.taskpulse.timer.data.prefs.AppSettings
import com.taskpulse.timer.graph
import com.taskpulse.timer.outsource.PromptBuilder
import com.taskpulse.timer.service.AlarmScheduler
import com.taskpulse.timer.service.ForegroundAppMonitor
import com.taskpulse.timer.ui.components.Dropdown
import com.taskpulse.timer.ui.components.SectionHeader
import com.taskpulse.timer.ui.components.SliderRow
import com.taskpulse.timer.ui.components.SwitchRow
import com.taskpulse.timer.widget.TaskPulseWidgetProvider
import com.taskpulse.timer.widget.WidgetConfigActivity
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SettingsViewModel(app: Application) : AndroidViewModel(app) {
    private val graph = app.graph
    val settings = graph.settings.flow.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun update(block: (AppSettings) -> AppSettings) = viewModelScope.launch {
        graph.settings.update(block)
        graph.controller.refreshEverything()
    }

    fun setFolder(context: Context, uri: Uri) = viewModelScope.launch {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        runCatching { context.contentResolver.takePersistableUriPermission(uri, flags) }
        graph.settings.update { it.copy(notesFolderUri = uri.toString()) }
        graph.feedback.regenerate()
        // Link notes for existing timers right away.
        graph.repo.getAll().forEach { graph.controller.writeNote(it.id, create = true) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onPermissions: () -> Unit, onTemplate: () -> Unit, onLog: () -> Unit, vm: SettingsViewModel = viewModel()) {
    val context = LocalContext.current
    val s by vm.settings.collectAsStateWithLifecycle()
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) vm.setFolder(context, uri)
    }
    Scaffold(topBar = { TopAppBar(title = { Text("Settings") }) }) { padding ->
        val settings = s ?: return@Scaffold
        Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            Card(Modifier.fillMaxWidth().clickable(onClick = onPermissions)) {
                ListItem(
                    headlineContent = { Text("Permissions & battery") },
                    supportingContent = { Text("Notifications, exact alarms, overlay, usage access, battery optimization") }
                )
            }

            SectionHeader("Notes folder (two-way Markdown sync)")
            val folderName = remember(settings.notesFolderUri) {
                settings.notesFolderUri?.let { runCatching { DocumentFile.fromTreeUri(context, Uri.parse(it))?.name }.getOrNull() ?: it }
            }
            Text(folderName?.let { "Folder: $it" } ?: "No folder chosen — notes and update_request.txt stay in app storage.",
                style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                Button(onClick = { folderPicker.launch(null) }) { Text(if (folderName == null) "Choose folder" else "Change folder") }
                if (folderName != null) OutlinedButton(onClick = { vm.update { it.copy(notesFolderUri = null) } }) { Text("Unlink") }
            }
            SwitchRow("Keep notes in sync automatically", settings.autoSyncNotes, { v -> vm.update { it.copy(autoSyncNotes = v) } },
                subtitle = "Writes on every timer change; re-reads edits on app open, resume, every 30 s while running, and every 15 min")

            SectionHeader("New timer defaults")
            DefaultDuration(settings.defaultDurationMin) { m -> vm.update { it.copy(defaultDurationMin = m) } }
            Dropdown("Preferred AI", AiTarget.entries, settings.defaultAiTarget, { it.label }, { v -> vm.update { it.copy(defaultAiTarget = v) } })
            SwitchRow("Notification shade timer on", settings.defaultNotification, { v -> vm.update { it.copy(defaultNotification = v) } })
            SwitchRow("Floating bubble on", settings.defaultBubble, { v -> vm.update { it.copy(defaultBubble = v) } })

            SectionHeader("Outsource to Claude / Gemini")
            Card(Modifier.fillMaxWidth().clickable(onClick = onTemplate)) {
                ListItem(headlineContent = { Text("Edit prompt template") },
                    supportingContent = { Text(settings.outsourceTemplate.lineSequence().take(2).joinToString(" "), maxLines = 2) })
            }
            Dropdown("Hand-off style", OutsourceMode.entries, settings.outsourceMode, { it.label }, { v -> vm.update { it.copy(outsourceMode = v) } },
                Modifier.padding(top = 8.dp))
            SwitchRow("Mark task outsourced on send", settings.markOutsourcedOnSend, { v -> vm.update { it.copy(markOutsourcedOnSend = v) } },
                subtitle = "Stops the timer with status 'outsourced' after sending")

            SectionHeader("Floating bubble")
            SliderRow("Size", settings.bubbleSizeDp.toFloat(), 36f..96f, "${settings.bubbleSizeDp} dp", { v -> vm.update { it.copy(bubbleSizeDp = v.toInt()) } })
            SliderRow("Opacity", settings.bubbleOpacity, 0.2f..1f, "${(settings.bubbleOpacity * 100).toInt()}%", { v -> vm.update { it.copy(bubbleOpacity = v) } })
            SwitchRow("Auto-dim when idle", settings.bubbleAutoDim, { v -> vm.update { it.copy(bubbleAutoDim = v) } })
            if (settings.bubbleAutoDim) {
                SliderRow("Dimmed opacity", settings.bubbleDimAlpha, 0.1f..1f, "${(settings.bubbleDimAlpha * 100).toInt()}%", { v -> vm.update { it.copy(bubbleDimAlpha = v) } })
                SliderRow("Dim after", settings.bubbleIdleSeconds.toFloat(), 1f..30f, "${settings.bubbleIdleSeconds} s", { v -> vm.update { it.copy(bubbleIdleSeconds = v.toInt()) } })
            }

            SectionHeader("Home screen widgets")
            PlacedWidgets(context)

            SectionHeader("Appearance")
            Dropdown("Theme", ThemeMode.entries, settings.themeMode, { it.label }, { v -> vm.update { it.copy(themeMode = v) } })
            if (Build.VERSION.SDK_INT >= 31) SwitchRow("Dynamic color (Material You)", settings.dynamicColor, { v -> vm.update { it.copy(dynamicColor = v) } })

            SectionHeader("Data")
            Card(Modifier.fillMaxWidth().clickable(onClick = onLog)) {
                ListItem(headlineContent = { Text("Activity log") }, supportingContent = { Text("Timer events, rule firings, note syncs") })
            }
            Spacer(Modifier.height(32.dp))
        }
    }
}

@Composable
private fun DefaultDuration(minutes: Int, onChange: (Int) -> Unit) {
    var text by remember(minutes) { mutableStateOf(minutes.toString()) }
    OutlinedTextField(text, { v -> text = v.filter(Char::isDigit).take(4); text.toIntOrNull()?.takeIf { it > 0 }?.let(onChange) },
        label = { Text("Default duration (minutes)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlacedWidgets(context: Context) {
    val ids = remember {
        AppWidgetManager.getInstance(context).getAppWidgetIds(ComponentName(context, TaskPulseWidgetProvider::class.java)).toList()
    }
    if (ids.isEmpty()) {
        Text("No widgets placed. Long-press your home screen → Widgets → TaskPulse Timer.", style = MaterialTheme.typography.bodySmall)
        OutlinedButton(onClick = {
            val mgr = AppWidgetManager.getInstance(context)
            if (mgr.isRequestPinAppWidgetSupported) {
                mgr.requestPinAppWidget(ComponentName(context, TaskPulseWidgetProvider::class.java), null, null)
            }
        }, modifier = Modifier.padding(top = 6.dp)) { Text("Add widget to home screen") }
        return
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ids.forEachIndexed { i, id ->
            AssistChip(onClick = {
                context.startActivity(
                    Intent(context, WidgetConfigActivity::class.java)
                        .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                        .putExtra(WidgetConfigActivity.EXTRA_FROM_APP, true)
                )
            }, label = { Text("Customize widget ${i + 1}") })
        }
    }
}

// --------------------------------------------------------------------------- template editor

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TemplateEditorScreen(onBack: () -> Unit, vm: SettingsViewModel = viewModel()) {
    val s by vm.settings.collectAsStateWithLifecycle()
    val settings = s
    var text by remember(settings == null) { mutableStateOf(settings?.outsourceTemplate ?: "") }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Outsource template") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                actions = {
                    TextButton(onClick = { text = PromptBuilder.DEFAULT_TEMPLATE }) { Text("Reset") }
                    TextButton(onClick = { vm.update { it.copy(outsourceTemplate = text) }; onBack() }) { Text("Save") }
                }
            )
        }
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(16.dp)) {
            Text("Tap a placeholder to append it. Placeholders are filled from the timer's record when you outsource.",
                style = MaterialTheme.typography.bodySmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(vertical = 8.dp)) {
                PromptBuilder.PLACEHOLDERS.forEach { (token, hint) ->
                    AssistChip(onClick = { text += token }, label = { Text("$token  ·  $hint") })
                }
            }
            OutlinedTextField(
                text, { text = it },
                textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                modifier = Modifier.fillMaxWidth(),
                minLines = 18
            )
        }
    }
}

// --------------------------------------------------------------------------- permissions / onboarding

private data class PermissionItem(
    val title: String,
    val why: String,
    val granted: Boolean,
    val optional: Boolean,
    val action: () -> Unit,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PermissionsScreen(onboarding: Boolean, onDone: () -> Unit, vm: SettingsViewModel = viewModel()) {
    val context = LocalContext.current
    val s by vm.settings.collectAsStateWithLifecycle()
    var refresh by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { refresh++ }

    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { refresh++ }
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) vm.setFolder(context, uri)
    }

    val items = remember(refresh, s?.notesFolderUri) {
        val pm = context.getSystemService(PowerManager::class.java)
        val pkgUri = Uri.parse("package:${context.packageName}")
        listOf(
            PermissionItem(
                "Notifications", "Live countdown in the shade, completion alerts, outsource nudges.",
                Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED,
                optional = false
            ) {
                if (Build.VERSION.SDK_INT >= 33) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                else context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
            },
            PermissionItem(
                "Alarms & reminders (exact alarms)", "Timers end and thresholds fire on the second, even in Doze.",
                AlarmScheduler(context).canScheduleExact(), optional = false
            ) {
                if (Build.VERSION.SDK_INT >= 31) context.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, pkgUri))
            },
            PermissionItem(
                "Display over other apps", "Floating bubble, and launching a source from automation while you're in another app.",
                Settings.canDrawOverlays(context), optional = true
            ) { context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, pkgUri)) },
            PermissionItem(
                "Usage access", "Detects when you open or leave a timer's source app (If/Then triggers).",
                ForegroundAppMonitor.hasUsageAccess(context), optional = true
            ) { context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) },
            PermissionItem(
                "Unrestricted battery", "Stops the system from killing the timer service on aggressive OEM builds.",
                pm?.isIgnoringBatteryOptimizations(context.packageName) == true, optional = true
            ) {
                @Suppress("BatteryLife")
                context.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkgUri))
            },
            PermissionItem(
                "Notes folder", "Two-way Markdown sync with Obsidian / Markor / Syncthing, and update_request.txt.",
                s?.notesFolderUri != null, optional = true
            ) { folderPicker.launch(null) },
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (onboarding) "Welcome to TaskPulse" else "Permissions") },
                navigationIcon = { if (!onboarding) IconButton(onClick = onDone) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } }
            )
        }
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            if (onboarding) {
                Text("Grant what you need now — everything can be changed later in Settings → Permissions.",
                    style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(bottom = 8.dp))
            }
            items.forEach { p ->
                Card(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            if (p.granted) Icons.Filled.CheckCircle else Icons.Filled.Warning, null,
                            tint = if (p.granted) MaterialTheme.colorScheme.primary
                            else if (p.optional) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error
                        )
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                            Text(p.title + if (p.optional) " (optional)" else "", style = MaterialTheme.typography.titleSmall)
                            Text(p.why, style = MaterialTheme.typography.bodySmall)
                        }
                        if (!p.granted) OutlinedButton(onClick = p.action) { Text("Grant") }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Text(
                "Sideloaded on Android 13+? If “Display over other apps” or “Usage access” are greyed out, open " +
                    "Settings → Apps → TaskPulse Timer → ⋮ → Allow restricted settings, then try again.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(16.dp))
            Button(onClick = {
                vm.update { it.copy(onboardingDone = true) }
                onDone()
            }, modifier = Modifier.fillMaxWidth()) { Text(if (onboarding) "Get started" else "Done") }
            Spacer(Modifier.height(32.dp))
        }
    }
}
