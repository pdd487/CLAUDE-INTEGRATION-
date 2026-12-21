package com.taskpulse.timer.ui.timers

import android.app.Application
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.taskpulse.timer.data.db.TimerWithRequirements
import com.taskpulse.timer.data.model.TimerStatus
import com.taskpulse.timer.graph
import com.taskpulse.timer.launch.Targets
import com.taskpulse.timer.notes.NoteResult
import com.taskpulse.timer.outsource.OutsourceLauncher
import com.taskpulse.timer.outsource.PromptBuilder
import com.taskpulse.timer.service.PendingIntents
import com.taskpulse.timer.util.TimeFmt
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

class TimerDetailViewModel(app: Application) : AndroidViewModel(app) {
    private val graph = app.graph
    private val ctl get() = graph.controller

    fun observe(id: Long): Flow<TimerWithRequirements?> = graph.repo.observe(id)
    fun toggle(id: Long) = viewModelScope.launch { ctl.toggle(id) }
    fun complete(id: Long) = viewModelScope.launch { ctl.complete(id) }
    fun reset(id: Long) = viewModelScope.launch { ctl.reset(id) }
    fun add(id: Long, m: Int) = viewModelScope.launch { ctl.addTime(id, m) }
    fun toggleReq(reqId: Long) = viewModelScope.launch { ctl.toggleRequirement(reqId) }
    fun setNotif(id: Long, on: Boolean) = viewModelScope.launch { ctl.setNotificationEnabled(id, on) }
    fun setBubble(id: Long, on: Boolean) = viewModelScope.launch { ctl.setBubbleEnabled(id, on) }
    fun setOutsourceable(id: Long, on: Boolean) = viewModelScope.launch { ctl.setOutsourceable(id, on) }
    fun duplicate(id: Long, then: (Long) -> Unit) = viewModelScope.launch { ctl.duplicate(id)?.let(then) }
    fun delete(id: Long, then: () -> Unit) = viewModelScope.launch { ctl.delete(id); then() }

    fun syncNote(id: Long, toast: (String) -> Unit) = viewModelScope.launch {
        toast(
            when (val r = ctl.writeNote(id, create = true)) {
                is NoteResult.Written -> if (r.external != null) "Merged note edits and re-synced" else "Note synced"
                NoteResult.NoFolder -> "Choose a notes folder in Settings first"
                is NoteResult.Failed -> r.message
                else -> "Note up to date"
            }
        )
    }

    fun copyPrompt(context: Context, t: TimerWithRequirements) = viewModelScope.launch {
        val template = graph.settings.current().outsourceTemplate
        OutsourceLauncher.copy(context, PromptBuilder.build(template, t, OutsourceLauncher.sourceLine(context, t)))
        Toast.makeText(context, "Outsource prompt copied", Toast.LENGTH_SHORT).show()
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TimerDetailScreen(timerId: Long, onBack: () -> Unit, onEdit: () -> Unit, vm: TimerDetailViewModel = viewModel()) {
    val context = LocalContext.current
    val flow = remember(timerId) { vm.observe(timerId) }
    val t by flow.collectAsStateWithLifecycle(initialValue = null)
    val now = rememberNow()
    var menu by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val toast: (String) -> Unit = { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(t?.timer?.title ?: "Timer", maxLines = 1) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                actions = {
                    IconButton(onClick = onEdit) { Icon(Icons.Filled.Edit, "Edit") }
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "More") }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(text = { Text("Duplicate") }, onClick = {
                                menu = false; vm.duplicate(timerId) { toast("Duplicated") }
                            })
                            DropdownMenuItem(text = { Text("Delete") }, leadingIcon = { Icon(Icons.Filled.Delete, null) }, onClick = {
                                menu = false; confirmDelete = true
                            })
                        }
                    }
                }
            )
        }
    ) { padding ->
        val item = t
        if (item == null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            return@Scaffold
        }
        val timer = item.timer
        val remaining = timer.remainingAt(now)
        val running = timer.status == TimerStatus.ACTIVE
        val accent = timer.urgencyColor?.let { Color(it) } ?: MaterialTheme.colorScheme.primary

        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            // Countdown ring.
            Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(
                    progress = { 1f - timer.progressAt(now) },
                    modifier = Modifier.size(220.dp),
                    strokeWidth = 10.dp,
                    color = accent,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                )
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(TimeFmt.clock(remaining), fontSize = 44.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, color = accent)
                    Text(timer.status.label, style = MaterialTheme.typography.labelLarge)
                    timer.deadlineAt(now)?.let { Text("Deadline ${TimeFmt.time(it)}", style = MaterialTheme.typography.bodySmall) }
                }
            }

            // Controls.
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
                if (timer.status.isFinished) {
                    Button(onClick = { vm.reset(timerId) }) { Icon(Icons.Filled.Replay, null); Text(" Reset") }
                    OutlinedButton(onClick = { vm.add(timerId, 5) }) { Text("+5m restart") }
                } else {
                    Button(onClick = { vm.toggle(timerId) }) {
                        Icon(if (running) Icons.Filled.Pause else Icons.Filled.PlayArrow, null)
                        Text(if (running) " Pause" else if (timer.status == TimerStatus.PAUSED) " Resume" else " Start")
                    }
                    OutlinedButton(onClick = { vm.add(timerId, 5) }) { Text("+5m") }
                    OutlinedButton(onClick = { vm.add(timerId, 10) }) { Text("+10m") }
                    FilledTonalButton(onClick = { vm.complete(timerId) }) { Icon(Icons.Filled.Check, null) }
                }
            }

            Spacer(Modifier.height(12.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (timer.hasSource) {
                    AssistChip(
                        onClick = { context.startActivity(PendingIntents.sourceIntent(context, timerId)) },
                        label = { Text("Open " + Targets.displayLabel(context, timer.sourceType, timer.sourceValue, timer.sourceLabel)) },
                        leadingIcon = { Icon(Icons.AutoMirrored.Filled.OpenInNew, null) }
                    )
                }
                AssistChip(
                    onClick = { context.startActivity(PendingIntents.outsourceIntent(context, timerId)) },
                    label = { Text("Outsource to Claude / Gemini") },
                    leadingIcon = { Icon(Icons.Filled.AutoAwesome, null) }
                )
                AssistChip(onClick = { vm.copyPrompt(context, item) }, label = { Text("Copy prompt") },
                    leadingIcon = { Icon(Icons.Filled.ContentCopy, null) })
                AssistChip(onClick = { vm.syncNote(timerId, toast) }, label = { Text("Sync note") },
                    leadingIcon = { Icon(Icons.Filled.Sync, null) })
                AssistChip(
                    onClick = { context.startActivity(context.graph.notes.shareIntent(item)) },
                    label = { Text("Export (Keep, etc.)") },
                    leadingIcon = { Icon(Icons.Filled.Share, null) }
                )
            }

            if (timer.reason.isNotBlank()) {
                SectionTitle("Reason")
                Text(timer.reason, style = MaterialTheme.typography.bodyMedium)
            }

            SectionTitle("Requirements (${item.requirements.count { it.done }}/${item.requirements.size})")
            if (item.requirements.isEmpty()) {
                Text("None — add them in Edit or as `- [ ] item` lines in the note.", style = MaterialTheme.typography.bodySmall)
            }
            item.requirements.forEach { r ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { vm.toggleReq(r.id) }) {
                    Checkbox(checked = r.done, onCheckedChange = { vm.toggleReq(r.id) })
                    Text(
                        r.label,
                        modifier = Modifier.weight(1f),
                        textDecoration = if (r.done) TextDecoration.LineThrough else null
                    )
                    if (r.link.isNotBlank()) {
                        IconButton(onClick = { context.startActivity(PendingIntents.sourceIntent(context, timerId, r.id)) }) {
                            Icon(Icons.AutoMirrored.Filled.OpenInNew, "Open link")
                        }
                    }
                }
            }

            SectionTitle("Surfaces")
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(horizontal = 12.dp)) {
                    com.taskpulse.timer.ui.components.SwitchRow("Notification shade timer", timer.notificationEnabled, { vm.setNotif(timerId, it) })
                    com.taskpulse.timer.ui.components.SwitchRow(
                        "Floating bubble", timer.bubbleEnabled, { vm.setBubble(timerId, it) },
                        subtitle = if (!android.provider.Settings.canDrawOverlays(context)) "Needs 'Display over other apps' (Settings → Permissions)" else null
                    )
                    com.taskpulse.timer.ui.components.SwitchRow("Outsourceable", timer.outsourceable, { vm.setOutsourceable(timerId, it) },
                        subtitle = "Preferred AI: ${timer.aiTarget.label}")
                }
            }

            SectionTitle("Details")
            Detail("Created", "${TimeFmt.readable(timer.createdAt)}\n${TimeFmt.iso(timer.createdAt)}")
            Detail("Duration", TimeFmt.human(timer.durationMs))
            timer.finishedAt?.let { Detail("Finished", TimeFmt.readable(it)) }
            timer.outsourcedAt?.let { Detail("Outsourced", TimeFmt.readable(it)) }
            if (timer.hasSource) Detail("Source", "${timer.sourceType.label}: ${Targets.canonical(timer.sourceType, timer.sourceValue)}")
            Detail("Note", timer.noteUri?.let { "Linked · synced ${timer.noteSyncedAt?.let(TimeFmt::short) ?: "never"}" } ?: "Not linked yet")
            if (timer.notes.isNotBlank()) Detail("Notes", timer.notes)
            HorizontalDivider(Modifier.padding(vertical = 16.dp))
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete timer?") },
            text = { Text("The linked note file is kept in your folder.") },
            confirmButton = { TextButton(onClick = { confirmDelete = false; vm.delete(timerId, onBack) }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 18.dp, bottom = 6.dp))
}

@Composable
private fun Detail(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(0.3f))
        Text(value, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(0.7f))
    }
}
