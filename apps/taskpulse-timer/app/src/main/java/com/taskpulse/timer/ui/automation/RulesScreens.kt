package com.taskpulse.timer.ui.automation

import android.app.Application
import android.widget.Toast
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.taskpulse.timer.data.model.AiTarget
import com.taskpulse.timer.data.model.TimerStatus
import com.taskpulse.timer.domain.automation.Action
import com.taskpulse.timer.domain.automation.ActionType
import com.taskpulse.timer.domain.automation.Condition
import com.taskpulse.timer.domain.automation.ConditionType
import com.taskpulse.timer.domain.automation.DefaultRules
import com.taskpulse.timer.domain.automation.ParamKind
import com.taskpulse.timer.domain.automation.Rule
import com.taskpulse.timer.domain.automation.Trigger
import com.taskpulse.timer.domain.automation.TriggerType
import com.taskpulse.timer.domain.automation.describe
import com.taskpulse.timer.graph
import com.taskpulse.timer.ui.components.ColorPickerRow
import com.taskpulse.timer.ui.components.Dropdown
import com.taskpulse.timer.ui.components.SectionHeader
import com.taskpulse.timer.ui.components.SwitchRow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class RulesViewModel(app: Application) : AndroidViewModel(app) {
    private val graph = app.graph
    val rules = graph.rules.observeAll().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    fun setEnabled(id: Long, on: Boolean) = viewModelScope.launch { graph.rules.setEnabled(id, on) }
    fun restoreDefaults(done: (Int) -> Unit) = viewModelScope.launch { done(graph.rules.seed(DefaultRules.all)) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RulesScreen(onEdit: (Long) -> Unit, vm: RulesViewModel = viewModel()) {
    val rules by vm.rules.collectAsStateWithLifecycle()
    val context = LocalContext.current
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("If / Then automation") },
                actions = {
                    TextButton(onClick = {
                        vm.restoreDefaults { n -> Toast.makeText(context, if (n == 0) "All default rules present" else "Restored $n rule(s)", Toast.LENGTH_SHORT).show() }
                    }) { Text("Restore defaults") }
                }
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = { onEdit(0) }, icon = { Icon(Icons.Filled.Add, null) }, text = { Text("New rule") })
        }
    ) { padding ->
        val list = rules ?: return@Scaffold
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding(), bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Text(
                    "Rules run top to bottom whenever their IF event happens. Actions never trigger other rules' events, so chains stay predictable.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            items(list, key = { it.id }) { rule ->
                Card(
                    Modifier.fillMaxWidth().clickable { onEdit(rule.id) },
                    colors = CardDefaults.cardColors(
                        containerColor = if (rule.enabled) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surfaceContainerLow
                    )
                ) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(rule.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.height(4.dp))
                            Text(rule.describe(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Spacer(Modifier.width(8.dp))
                        Switch(checked = rule.enabled, onCheckedChange = { vm.setEnabled(rule.id, it) })
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------------- builder

class RuleEditViewModel(app: Application) : AndroidViewModel(app) {
    private val graph = app.graph
    var rule by mutableStateOf<Rule?>(null)
        private set
    private var loaded: Long? = null
    val timers = graph.repo.observeAll().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun load(id: Long) {
        if (loaded == id) return
        loaded = id
        viewModelScope.launch {
            rule = graph.rules.get(id) ?: Rule(
                name = "",
                trigger = Trigger(TriggerType.TIMER_STARTED),
                actions = listOf(Action(ActionType.SET_NOTIFICATION, bool = true)),
            )
        }
    }

    fun update(block: (Rule) -> Rule) { rule = rule?.let(block) }

    fun save(done: () -> Unit) = viewModelScope.launch {
        val r = rule ?: return@launch
        graph.rules.save(r.copy(name = r.name.ifBlank { r.describe().take(48) }))
        done()
    }

    fun delete(done: () -> Unit) = viewModelScope.launch {
        rule?.id?.takeIf { it > 0 }?.let { graph.rules.delete(it) }
        done()
    }

    fun test(timerId: Long?, result: (Boolean) -> Unit) = viewModelScope.launch {
        val r = rule ?: return@launch
        result(graph.engine.test(r, timerId))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RuleEditScreen(ruleId: Long, onDone: () -> Unit, vm: RuleEditViewModel = viewModel()) {
    LaunchedEffect(ruleId) { vm.load(ruleId) }
    val context = LocalContext.current
    val timers by vm.timers.collectAsStateWithLifecycle()
    val rule = vm.rule

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (ruleId == 0L) "New rule" else "Edit rule") },
                navigationIcon = { IconButton(onClick = onDone) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                actions = {
                    if (ruleId != 0L) IconButton(onClick = { vm.delete(onDone) }) { Icon(Icons.Filled.Delete, "Delete") }
                    TextButton(onClick = { vm.save(onDone) }, enabled = rule?.actions?.isNotEmpty() == true) { Text("Save") }
                }
            )
        }
    ) { padding ->
        if (rule == null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            return@Scaffold
        }
        Column(
            Modifier.padding(padding).fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)
        ) {
            OutlinedTextField(rule.name, { v -> vm.update { it.copy(name = v) } }, label = { Text("Rule name") },
                singleLine = true, modifier = Modifier.fillMaxWidth())
            SwitchRow("Enabled", rule.enabled, { v -> vm.update { it.copy(enabled = v) } })
            Card(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                Text(rule.describe(), Modifier.padding(12.dp), style = MaterialTheme.typography.bodyMedium)
            }

            SectionHeader("IF")
            Dropdown("Trigger", TriggerType.entries, rule.trigger.type, { it.label }, { t ->
                vm.update { it.copy(trigger = it.trigger.copy(type = t, minutes = if (t == TriggerType.TIME_REMAINING) it.trigger.minutes.takeIf { m -> m > 0 } ?: 5 else 0)) }
            })
            when (rule.trigger.type.param) {
                ParamKind.MINUTES -> MinutesField("Minutes remaining (0 = expired)", rule.trigger.minutes) { m -> vm.update { it.copy(trigger = it.trigger.copy(minutes = m)) } }
                ParamKind.OPTIONAL_BOOL -> Dropdown("When", listOf<Boolean?>(null, true, false), rule.trigger.flag,
                    { when (it) { null -> "Any change"; true -> "Turned on"; false -> "Turned off" } },
                    { f -> vm.update { it.copy(trigger = it.trigger.copy(flag = f)) } }, Modifier.padding(top = 8.dp))
                else -> Unit
            }

            SectionHeader("AND (all must be true)")
            rule.conditions.forEachIndexed { i, c ->
                ConditionEditor(c,
                    onChange = { nc -> vm.update { r -> r.copy(conditions = r.conditions.mapIndexed { j, x -> if (j == i) nc else x }) } },
                    onRemove = { vm.update { r -> r.copy(conditions = r.conditions.filterIndexed { j, _ -> j != i }) } })
            }
            OutlinedButton(onClick = { vm.update { it.copy(conditions = it.conditions + Condition(ConditionType.OUTSOURCEABLE_IS)) } }) {
                Icon(Icons.Filled.Add, null); Text(" Add condition")
            }

            SectionHeader("THEN (in order)")
            rule.actions.forEachIndexed { i, a ->
                ActionEditor(a,
                    onChange = { na -> vm.update { r -> r.copy(actions = r.actions.mapIndexed { j, x -> if (j == i) na else x }) } },
                    onRemove = { vm.update { r -> r.copy(actions = r.actions.filterIndexed { j, _ -> j != i }) } })
            }
            OutlinedButton(onClick = { vm.update { it.copy(actions = it.actions + Action(ActionType.REFRESH_SURFACES)) } }) {
                Icon(Icons.Filled.Add, null); Text(" Add action")
            }

            SectionHeader("Test")
            val testTarget = timers.firstOrNull { it.timer.status.isLive } ?: timers.firstOrNull()
            Text(
                testTarget?.let { "Runs the THEN actions now against \"${it.timer.title}\" (if conditions pass)." }
                    ?: "Create a timer to test timer actions.",
                style = MaterialTheme.typography.bodySmall
            )
            Button(onClick = {
                vm.test(testTarget?.id) { ok ->
                    Toast.makeText(context, if (ok) "Actions ran" else "Conditions not met", Toast.LENGTH_SHORT).show()
                }
            }, modifier = Modifier.padding(top = 6.dp)) { Text("Run now") }
            Spacer(Modifier.height(48.dp))
        }
    }
}

@Composable
private fun MinutesField(label: String, value: Int, onChange: (Int) -> Unit) {
    var text by androidx.compose.runtime.remember(value) { mutableStateOf(value.toString()) }
    OutlinedTextField(
        text,
        { v -> text = v.filter(Char::isDigit).take(4); text.toIntOrNull()?.let(onChange) },
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
    )
}

@Composable
private fun EditorCard(onRemove: () -> Unit, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) { content() }
            IconButton(onClick = onRemove) { Icon(Icons.Filled.Close, "Remove") }
        }
    }
}

@Composable
private fun ConditionEditor(c: Condition, onChange: (Condition) -> Unit, onRemove: () -> Unit) = EditorCard(onRemove) {
    Dropdown("Condition", ConditionType.entries, c.type, { it.label }, { onChange(c.copy(type = it)) })
    when (c.type.param) {
        ParamKind.BOOL -> SwitchRow(if (c.bool) "is true" else "is false", c.bool, { onChange(c.copy(bool = it)) })
        ParamKind.MINUTES -> MinutesField("Minutes", c.minutes) { onChange(c.copy(minutes = it)) }
        ParamKind.STATUS -> Dropdown("Status", TimerStatus.entries, c.status, { it.label }, { onChange(c.copy(status = it)) }, Modifier.padding(top = 8.dp))
        ParamKind.AI -> Dropdown("AI", AiTarget.entries, c.ai, { it.label }, { onChange(c.copy(ai = it)) }, Modifier.padding(top = 8.dp))
        ParamKind.INDEX -> MinutesField("Count", c.count) { onChange(c.copy(count = it)) }
        else -> Unit
    }
}

@Composable
private fun ActionEditor(a: Action, onChange: (Action) -> Unit, onRemove: () -> Unit) = EditorCard(onRemove) {
    Dropdown("Action", ActionType.entries, a.type, { it.label }, { onChange(a.copy(type = it)) })
    when (a.type.param) {
        ParamKind.BOOL -> SwitchRow(if (a.bool) "Turn on / show" else "Turn off / hide", a.bool, { onChange(a.copy(bool = it)) })
        ParamKind.MINUTES -> MinutesField("Minutes", a.minutes) { onChange(a.copy(minutes = it.coerceAtLeast(1))) }
        ParamKind.INDEX -> MinutesField("Requirement number (1 = first)", a.index) { onChange(a.copy(index = it.coerceAtLeast(1))) }
        ParamKind.COLOR -> Column {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                OutlinedButton(onClick = { onChange(a.copy(color = DefaultRules.AMBER)) }) { Text("Amber") }
                OutlinedButton(onClick = { onChange(a.copy(color = DefaultRules.RED)) }) { Text("Red") }
            }
            ColorPickerRow("Urgency color", a.color) { onChange(a.copy(color = it)) }
        }
        ParamKind.TEXT -> OutlinedTextField(a.text, { onChange(a.copy(text = it)) }, label = { Text("Text") },
            singleLine = true, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
        else -> Unit
    }
}
