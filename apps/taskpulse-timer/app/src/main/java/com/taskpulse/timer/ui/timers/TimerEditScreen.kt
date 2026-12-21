package com.taskpulse.timer.ui.timers

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.IntentCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.taskpulse.timer.data.model.AiTarget
import com.taskpulse.timer.data.model.AlertMode
import com.taskpulse.timer.domain.RequirementDraft
import com.taskpulse.timer.domain.TimerDraft
import com.taskpulse.timer.domain.toDraft
import com.taskpulse.timer.graph
import com.taskpulse.timer.launch.Targets
import com.taskpulse.timer.ui.components.AppPickerDialog
import com.taskpulse.timer.ui.components.Dropdown
import com.taskpulse.timer.ui.components.DurationPicker
import com.taskpulse.timer.ui.components.SectionHeader
import com.taskpulse.timer.ui.components.SourceEditor
import com.taskpulse.timer.ui.components.SwitchRow
import kotlinx.coroutines.launch

class TimerEditViewModel(app: Application) : AndroidViewModel(app) {
    private val graph = app.graph
    /** Compose state (not a Flow) so text fields update synchronously and keep their cursor. */
    var draft by mutableStateOf<TimerDraft?>(null)
        private set
    private var loadedId: Long? = null

    fun load(id: Long) {
        if (loadedId == id) return
        loadedId = id
        viewModelScope.launch {
            draft = if (id > 0) {
                graph.repo.get(id)?.toDraft() ?: TimerDraft()
            } else {
                val s = graph.settings.current()
                TimerDraft(
                    durationMs = s.defaultDurationMin * 60_000L,
                    aiTarget = s.defaultAiTarget,
                    notificationEnabled = s.defaultNotification,
                    bubbleEnabled = s.defaultBubble,
                    startNow = true,
                )
            }
        }
    }

    fun update(block: (TimerDraft) -> TimerDraft) { draft = draft?.let(block) }

    fun save(onSaved: (Long) -> Unit) {
        val d = draft ?: return
        viewModelScope.launch {
            val id = if (d.id == 0L) graph.controller.create(d) else { graph.controller.update(d); d.id }
            onSaved(id)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimerEditScreen(timerId: Long, onDone: (Long) -> Unit, onBack: () -> Unit, vm: TimerEditViewModel = viewModel()) {
    LaunchedEffect(timerId) { vm.load(timerId) }
    val d = vm.draft

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (timerId == 0L) "New timer" else "Edit timer") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                actions = {
                    TextButton(onClick = { vm.save(onDone) }, enabled = d?.title?.isNotBlank() == true) {
                        Text(if (timerId == 0L && d?.startNow == true) "Start" else "Save")
                    }
                }
            )
        }
    ) { padding ->
        val draft = d
        if (draft == null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            return@Scaffold
        }
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
        ) {
            OutlinedTextField(draft.title, { v -> vm.update { it.copy(title = v) } }, label = { Text("Task title") },
                singleLine = true, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(draft.reason, { v -> vm.update { it.copy(reason = v) } }, label = { Text("Reason — why this task exists") },
                minLines = 2, modifier = Modifier.fillMaxWidth())

            SectionHeader("Time")
            DurationPicker(draft.durationMs) { ms -> vm.update { it.copy(durationMs = ms) } }
            if (timerId == 0L) SwitchRow("Start immediately", draft.startNow, { v -> vm.update { it.copy(startNow = v) } })

            SectionHeader("Source — what tapping the title opens")
            SourceEditor(draft.sourceType, draft.sourceValue, draft.sourceLabel) { type, value, label ->
                vm.update { it.copy(sourceType = type, sourceValue = value, sourceLabel = label) }
            }

            SectionHeader("Requirements")
            RequirementsEditor(draft.requirements) { list -> vm.update { it.copy(requirements = list) } }

            SectionHeader("Outsourcing")
            SwitchRow("Outsourceable to AI", draft.outsourceable, { v -> vm.update { it.copy(outsourceable = v) } },
                subtitle = "Enables the 5-minute outsource nudge and one-tap hand-off")
            Dropdown("Preferred AI", AiTarget.entries, draft.aiTarget, { it.label }, { v -> vm.update { it.copy(aiTarget = v) } })

            SectionHeader("Surfaces & alerts")
            SwitchRow("Notification shade timer", draft.notificationEnabled, { v -> vm.update { it.copy(notificationEnabled = v) } })
            SwitchRow("Floating bubble", draft.bubbleEnabled, { v -> vm.update { it.copy(bubbleEnabled = v) } })
            Dropdown("When the timer ends", AlertMode.entries, draft.alertMode, { it.label }, { v -> vm.update { it.copy(alertMode = v) } })
            if (draft.alertMode == AlertMode.ALERT_ON_COMPLETE) {
                SoundPicker(draft.soundUri) { uri -> vm.update { it.copy(soundUri = uri) } }
                SwitchRow("Vibrate", draft.vibrate, { v -> vm.update { it.copy(vibrate = v) } })
            }

            SectionHeader("Constraints & notes")
            OutlinedTextField(draft.notes, { v -> vm.update { it.copy(notes = v) } }, label = { Text("Notes (included in note + outsource prompt)") },
                minLines = 3, modifier = Modifier.fillMaxWidth())

            Spacer(Modifier.height(16.dp))
            Button(onClick = { vm.save(onDone) }, enabled = draft.title.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
                Text(if (timerId == 0L) (if (draft.startNow) "Create & start" else "Create") else "Save changes")
            }
            Spacer(Modifier.height(32.dp))
        }
    }
}

@Composable
private fun RequirementsEditor(items: List<RequirementDraft>, onChange: (List<RequirementDraft>) -> Unit) {
    val context = LocalContext.current
    var pickAppFor by remember { mutableStateOf<Int?>(null) }
    var pickFileFor by remember { mutableStateOf<Int?>(null) }
    val docPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        val idx = pickFileFor
        if (uri != null && idx != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            onChange(items.mapIndexed { i, r -> if (i == idx) r.copy(link = uri.toString()) else r })
        }
        pickFileFor = null
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items.forEachIndexed { index, r ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(r.done, { v -> onChange(items.mapIndexed { i, x -> if (i == index) x.copy(done = v) else x }) })
                        OutlinedTextField(
                            r.label,
                            { v -> onChange(items.mapIndexed { i, x -> if (i == index) x.copy(label = v) else x }) },
                            label = { Text("Requirement ${index + 1}") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = { onChange(items.filterIndexed { i, _ -> i != index }) }) { Icon(Icons.Filled.Close, "Remove") }
                    }
                    OutlinedTextField(
                        r.link,
                        { v -> onChange(items.mapIndexed { i, x -> if (i == index) x.copy(link = v) else x }) },
                        label = { Text("Jump-to link (optional)") },
                        supportingText = { Text("https://…, tel:…, geo:…, android-app://package, content://…") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { pickAppFor = index }) { Icon(Icons.Filled.Apps, null); Text(" App") }
                        OutlinedButton(onClick = { pickFileFor = index; docPicker.launch(arrayOf("*/*")) }) { Text("File…") }
                    }
                }
            }
        }
        OutlinedButton(onClick = { onChange(items + RequirementDraft("")) }) { Icon(Icons.Filled.Add, null); Text(" Add requirement") }
    }

    pickAppFor?.let { idx ->
        AppPickerDialog(
            onPick = { app ->
                onChange(items.mapIndexed { i, r ->
                    if (i == idx) r.copy(link = Targets.APP_SCHEME + app.packageName, label = r.label.ifBlank { "Open ${app.label}" }) else r
                })
                pickAppFor = null
            },
            onDismiss = { pickAppFor = null }
        )
    }
}

@Composable
private fun SoundPicker(current: String?, onPick: (String?) -> Unit) {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val uri = result.data?.let {
                IntentCompat.getParcelableExtra(it, RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
            }
            onPick(uri?.toString())
        }
    }
    val name = remember(current) {
        current?.let { runCatching { RingtoneManager.getRingtone(context, Uri.parse(it))?.getTitle(context) }.getOrNull() }
            ?: "Default notification sound"
    }
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Completion sound", style = MaterialTheme.typography.bodyLarge)
            Text(name, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        OutlinedButton(onClick = {
            launcher.launch(
                Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
                    .putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALL)
                    .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                    .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                    .putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, current?.let(Uri::parse))
            )
        }) { Text("Choose") }
    }
}
