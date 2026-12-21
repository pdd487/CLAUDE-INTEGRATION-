package com.taskpulse.timer.ui.timers

import android.app.Application
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.taskpulse.timer.data.db.TimerWithRequirements
import com.taskpulse.timer.data.model.TimerStatus
import com.taskpulse.timer.graph
import com.taskpulse.timer.util.TimeFmt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class TimerListViewModel(app: Application) : AndroidViewModel(app) {
    private val graph = app.graph
    val timers = graph.repo.observeAll().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    fun toggle(id: Long) = viewModelScope.launch { graph.controller.toggle(id) }
    fun complete(id: Long) = viewModelScope.launch { graph.controller.complete(id) }
    fun reset(id: Long) = viewModelScope.launch { graph.controller.reset(id) }
}

/** Ticks once a second while visible, for live countdown text in Compose. */
@Composable
fun rememberNow(): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1000 - now % 1000)
        }
    }
    return now
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimerListScreen(onOpen: (Long) -> Unit, onCreate: () -> Unit, onLog: () -> Unit, vm: TimerListViewModel = viewModel()) {
    val timers by vm.timers.collectAsStateWithLifecycle()
    val now = rememberNow()
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("TaskPulse") },
                actions = { IconButton(onClick = onLog) { Icon(Icons.Filled.History, "Activity log") } }
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = onCreate, icon = { Icon(Icons.Filled.Add, null) }, text = { Text("New timer") })
        }
    ) { padding ->
        val list = timers
        when {
            list == null -> Unit
            list.isEmpty() -> EmptyState(Modifier.padding(padding))
            else -> {
                val live = list.filter { !it.timer.status.isFinished }
                val done = list.filter { it.timer.status.isFinished }
                LazyColumn(
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 4.dp, bottom = 96.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(live, key = { it.id }) { t ->
                        TimerCard(t, now, onOpen = { onOpen(t.id) }, onToggle = { vm.toggle(t.id) }, onDone = { vm.complete(t.id) }, onReset = { vm.reset(t.id) })
                    }
                    if (done.isNotEmpty()) {
                        item { Text("Finished", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 12.dp)) }
                        items(done, key = { it.id }) { t ->
                            TimerCard(t, now, onOpen = { onOpen(t.id) }, onToggle = { vm.toggle(t.id) }, onDone = { vm.complete(t.id) }, onReset = { vm.reset(t.id) })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyState(modifier: Modifier) {
    Box(modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("No timers yet", style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(8.dp))
            Text(
                "Create a timer, attach what it's for (an app, link, file, number or place), and TaskPulse " +
                    "keeps it in your shade, widget, bubble and notes.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun TimerCard(t: TimerWithRequirements, now: Long, onOpen: () -> Unit, onToggle: () -> Unit, onDone: () -> Unit, onReset: () -> Unit) {
    val timer = t.timer
    val remaining = timer.remainingAt(now)
    val urgency = timer.urgencyColor?.let { Color(it) }
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onOpen),
        colors = CardDefaults.cardColors(
            containerColor = if (timer.status == TimerStatus.ACTIVE) MaterialTheme.colorScheme.primaryContainer
            else MaterialTheme.colorScheme.surfaceContainerHigh
        )
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(timer.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        buildString {
                            append(timer.status.label)
                            if (timer.status == TimerStatus.ACTIVE) timer.endAtEpochMs?.let { append(" · ends ${TimeFmt.time(it)}") }
                            if (timer.outsourceable) append(" · ✦ ${timer.aiTarget.label}")
                            if (t.requirements.isNotEmpty()) append(" · ${t.requirements.count { it.done }}/${t.requirements.size}")
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = urgency ?: MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    TimeFmt.clock(remaining),
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 26.sp,
                    color = urgency ?: MaterialTheme.colorScheme.onSurface
                )
            }
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = { 1f - timer.progressAt(now) },
                modifier = Modifier.fillMaxWidth(),
                color = urgency ?: MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (timer.status.isFinished) {
                    FilledTonalIconButton(onClick = onReset) { Icon(Icons.Filled.Replay, "Reset") }
                } else {
                    FilledTonalIconButton(onClick = onToggle) {
                        Icon(if (timer.status == TimerStatus.ACTIVE) Icons.Filled.Pause else Icons.Filled.PlayArrow, "Start or pause")
                    }
                    FilledTonalIconButton(onClick = onDone) { Icon(Icons.Filled.Check, "Done") }
                }
                Spacer(Modifier.width(4.dp))
                Text(
                    timer.reason,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.align(Alignment.CenterVertically).weight(1f)
                )
            }
        }
    }
}
