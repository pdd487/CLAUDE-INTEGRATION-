package com.taskpulse.timer.outsource

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.taskpulse.timer.data.db.TimerWithRequirements
import com.taskpulse.timer.data.model.AiTarget
import com.taskpulse.timer.data.prefs.AppSettings
import com.taskpulse.timer.graph
import com.taskpulse.timer.ui.theme.TaskPulseTheme
import kotlinx.coroutines.launch

/**
 * The two-tap hand-off: tap "Outsource" anywhere (app, widget, shade, bubble) → this sheet →
 * tap "Send to Claude" / "Send to Gemini". With EXTRA_AUTO_SEND (notification actions) it sends
 * immediately and closes.
 */
class OutsourceActivity : ComponentActivity() {

    companion object {
        const val EXTRA_TIMER_ID = "timer_id"
        const val EXTRA_TARGET = "target"
        const val EXTRA_AUTO_SEND = "auto_send"
    }

    private data class Loaded(val timer: TimerWithRequirements, val prompt: String, val settings: AppSettings)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val timerId = intent.getLongExtra(EXTRA_TIMER_ID, 0)
        val target = intent.getStringExtra(EXTRA_TARGET)?.let { runCatching { AiTarget.valueOf(it) }.getOrNull() }
        val autoSend = intent.getBooleanExtra(EXTRA_AUTO_SEND, false)

        if (autoSend && target != null) {
            lifecycleScope.launch {
                val loaded = load(timerId)
                if (loaded != null) send(loaded, target, loaded.settings.markOutsourcedOnSend)
                finish()
            }
            return
        }

        setContent {
            var loaded by remember { mutableStateOf<Loaded?>(null) }
            var missing by remember { mutableStateOf(false) }
            LaunchedEffect(timerId) {
                loaded = load(timerId)
                missing = loaded == null
            }
            val settings = loaded?.settings ?: AppSettings()
            TaskPulseTheme(settings.themeMode, settings.dynamicColor) {
                Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.BottomCenter) {
                    Card(
                        Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        elevation = CardDefaults.cardElevation(8.dp)
                    ) {
                        val l = loaded
                        when {
                            missing -> Column(Modifier.padding(20.dp)) {
                                Text("That timer no longer exists.")
                                TextButton(onClick = { finish() }) { Text("Close") }
                            }
                            l == null -> Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                            else -> Sheet(l, preferred = target ?: l.timer.timer.aiTarget)
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun Sheet(l: Loaded, preferred: AiTarget) {
        var markOutsourced by remember { mutableStateOf(l.settings.markOutsourcedOnSend) }
        Column(Modifier.padding(20.dp)) {
            Text("Outsource this task", style = MaterialTheme.typography.titleLarge)
            Text(l.timer.timer.title, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(12.dp))
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                Text(
                    l.prompt,
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    modifier = Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState()).padding(12.dp)
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(markOutsourced, { markOutsourced = it })
                Text("Mark as outsourced (stops the timer)", style = MaterialTheme.typography.bodyMedium)
            }
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                val claudeFirst = preferred != AiTarget.GEMINI
                if (claudeFirst) {
                    Button(onClick = { sendAndClose(l, AiTarget.CLAUDE, markOutsourced) }, modifier = Modifier.weight(1f)) { Text("Send to Claude") }
                    OutlinedButton(onClick = { sendAndClose(l, AiTarget.GEMINI, markOutsourced) }, modifier = Modifier.weight(1f)) { Text("Send to Gemini") }
                } else {
                    Button(onClick = { sendAndClose(l, AiTarget.GEMINI, markOutsourced) }, modifier = Modifier.weight(1f)) { Text("Send to Gemini") }
                    OutlinedButton(onClick = { sendAndClose(l, AiTarget.CLAUDE, markOutsourced) }, modifier = Modifier.weight(1f)) { Text("Send to Claude") }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                TextButton(onClick = {
                    OutsourceLauncher.copy(this@OutsourceActivity, l.prompt)
                    Toast.makeText(this@OutsourceActivity, "Prompt copied", Toast.LENGTH_SHORT).show()
                }) { Text("Copy") }
                TextButton(onClick = { OutsourceLauncher.shareSheet(this@OutsourceActivity, l.prompt) }) { Text("Share…") }
                TextButton(onClick = {
                    OutsourceLauncher.openInBrowser(this@OutsourceActivity, l.prompt, preferred); finish()
                }) { Text("Browser") }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { finish() }) { Text("Close") }
            }
        }
    }

    private suspend fun load(timerId: Long): Loaded? {
        val graph = applicationContext.graph
        val t = graph.repo.get(timerId) ?: return null
        val s = graph.settings.current()
        val prompt = PromptBuilder.build(s.outsourceTemplate, t, OutsourceLauncher.sourceLine(this, t))
        return Loaded(t, prompt, s)
    }

    private fun sendAndClose(l: Loaded, target: AiTarget, markOutsourced: Boolean) {
        lifecycleScope.launch {
            send(l, target, markOutsourced)
            finish()
        }
    }

    private suspend fun send(l: Loaded, target: AiTarget, markOutsourced: Boolean) {
        val graph = applicationContext.graph
        val result = OutsourceLauncher.send(this, l.prompt, target, l.settings.outsourceMode)
        Toast.makeText(this, result.message, Toast.LENGTH_SHORT).show()
        graph.notifications.cancelAlertsFor(l.timer.id)
        graph.appScope.launch {
            graph.controller.recordOutsourced(l.timer.id, target)
            if (markOutsourced) graph.controller.markOutsourced(l.timer.id)
        }
    }
}
