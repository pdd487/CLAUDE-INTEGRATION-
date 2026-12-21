package com.taskpulse.timer.ui.feedback

import android.app.Application
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.taskpulse.timer.data.model.AiTarget
import com.taskpulse.timer.feedback.FeedbackCategories
import com.taskpulse.timer.graph
import com.taskpulse.timer.outsource.OutsourceLauncher
import com.taskpulse.timer.util.TimeFmt
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class FeedbackViewModel(app: Application) : AndroidViewModel(app) {
    private val graph = app.graph
    val items = graph.feedback.observeAll().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val settings = graph.settings.flow.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun add(category: String, text: String, done: (Boolean) -> Unit) = viewModelScope.launch {
        val safUri = graph.feedback.add(category, text)
        done(safUri != null)
    }

    fun delete(id: Long) = viewModelScope.launch { graph.feedback.delete(id) }
    fun archive(done: (Int) -> Unit) = viewModelScope.launch { done(graph.feedback.archiveSent()) }
    fun clearArchived() = viewModelScope.launch { graph.feedback.clearArchived() }
    fun withPrompt(block: (String) -> Unit) = viewModelScope.launch { block(graph.feedback.prompt()) }
    fun regenerate() = viewModelScope.launch { graph.feedback.regenerate() }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun FeedbackScreen(vm: FeedbackViewModel = viewModel()) {
    val context = LocalContext.current
    val items by vm.items.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    var text by remember { mutableStateOf("") }
    var category by remember { mutableStateOf<String?>(null) }
    var confirmArchive by remember { mutableStateOf(false) }
    val toast: (String) -> Unit = { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
    val active = items.filter { !it.archived }
    val archived = items.filter { it.archived }

    Scaffold(topBar = { TopAppBar(title = { Text("Updates & Feedback") }) }) { padding ->
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding(), bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.imePadding()
        ) {
            item {
                Text(
                    "Jot down suggestions, bugs or changes any time. Everything is kept in update_request.txt " +
                        (if (settings?.notesFolderUri != null) "in your notes folder " else "(choose a folder in Settings to mirror it) ") +
                        "formatted as a ready-to-paste prompt for Claude or Gemini.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            item {
                OutlinedTextField(text, { text = it }, label = { Text("Suggestion, bug or change") }, minLines = 3, modifier = Modifier.fillMaxWidth())
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FeedbackCategories.all.forEach { c ->
                        FilterChip(selected = category == c, onClick = { category = if (category == c) null else c }, label = { Text(c) })
                    }
                }
                Button(
                    onClick = {
                        vm.add(category ?: FeedbackCategories.GENERAL, text) { mirrored ->
                            toast(if (mirrored) "Added — update_request.txt updated" else "Added (saved in app storage)")
                        }
                        text = ""
                    },
                    enabled = text.isNotBlank(),
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Add to update log") }
            }
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text("${active.size} open item(s)", style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.height(8.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            FilledTonalButton(onClick = {
                                vm.withPrompt { OutsourceLauncher.copy(context, it, "TaskPulse update request"); toast("Full update prompt copied") }
                            }) { Icon(Icons.Filled.ContentCopy, null); Text(" Copy full prompt") }
                            OutlinedButton(onClick = {
                                vm.regenerate()
                                context.startActivity(context.graph.feedback.shareIntent())
                            }) { Icon(Icons.Filled.Share, null); Text(" Share .txt") }
                            OutlinedButton(onClick = {
                                vm.withPrompt { toast(OutsourceLauncher.send(context, it, AiTarget.CLAUDE, settings?.outsourceMode ?: com.taskpulse.timer.data.model.OutsourceMode.CLIPBOARD_AND_LAUNCH).message) }
                            }) { Icon(Icons.Filled.AutoAwesome, null); Text(" Send to Claude") }
                            OutlinedButton(onClick = {
                                vm.withPrompt { toast(OutsourceLauncher.send(context, it, AiTarget.GEMINI, settings?.outsourceMode ?: com.taskpulse.timer.data.model.OutsourceMode.CLIPBOARD_AND_LAUNCH).message) }
                            }) { Icon(Icons.Filled.AutoAwesome, null); Text(" Send to Gemini") }
                            TextButton(onClick = { confirmArchive = true }, enabled = active.isNotEmpty()) {
                                Icon(Icons.Filled.Archive, null); Text(" Archive sent")
                            }
                        }
                    }
                }
            }
            items(active, key = { it.id }) { f ->
                Card(Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
                        Column(Modifier.weight(1f)) {
                            Text("${f.category} · ${TimeFmt.short(f.at)}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                            Text(f.text, style = MaterialTheme.typography.bodyMedium)
                        }
                        IconButton(onClick = { vm.delete(f.id) }) { Icon(Icons.Filled.Delete, "Delete") }
                    }
                }
            }
            if (archived.isNotEmpty()) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Archived (${archived.size})", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                        TextButton(onClick = { vm.clearArchived() }) { Text("Clear archived") }
                    }
                }
                items(archived, key = { it.id }) { f ->
                    Text(
                        "• [${f.category}] ${f.text.lineSequence().first()}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                }
            }
        }
    }

    if (confirmArchive) {
        AlertDialog(
            onDismissRequest = { confirmArchive = false },
            title = { Text("Archive ${active.size} item(s)?") },
            text = { Text("They move to update_request_archive.txt and update_request.txt starts fresh.") },
            confirmButton = { TextButton(onClick = { confirmArchive = false; vm.archive { toast("Archived $it item(s)") } }) { Text("Archive") } },
            dismissButton = { TextButton(onClick = { confirmArchive = false }) { Text("Cancel") } }
        )
    }
}
