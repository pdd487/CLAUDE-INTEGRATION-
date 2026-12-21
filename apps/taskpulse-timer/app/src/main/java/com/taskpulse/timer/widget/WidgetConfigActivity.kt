package com.taskpulse.timer.widget

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.taskpulse.timer.data.db.TimerWithRequirements
import com.taskpulse.timer.data.db.WidgetConfigEntity
import com.taskpulse.timer.data.model.ProgressStyle
import com.taskpulse.timer.data.model.WidgetFont
import com.taskpulse.timer.graph
import com.taskpulse.timer.ui.components.ColorPickerRow
import com.taskpulse.timer.ui.components.Dropdown
import com.taskpulse.timer.ui.components.SectionHeader
import com.taskpulse.timer.ui.components.SliderRow
import com.taskpulse.timer.ui.components.SwitchRow
import com.taskpulse.timer.ui.theme.TaskPulseTheme
import kotlinx.coroutines.launch

/** Launched on widget placement, on long-press → Reconfigure (Android 12+), and from Settings. */
class WidgetConfigActivity : ComponentActivity() {

    companion object {
        const val EXTRA_FROM_APP = "from_app"
    }

    private var appWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        appWidgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        // Cancelling placement must remove the half-added widget.
        setResult(Activity.RESULT_CANCELED, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId))
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }
        val graph = applicationContext.graph
        setContent {
            val settings by graph.settings.flow.collectAsStateWithLifecycle(initialValue = null)
            var cfg by remember { mutableStateOf<WidgetConfigEntity?>(null) }
            var timers by remember { mutableStateOf<List<TimerWithRequirements>>(emptyList()) }
            LaunchedEffect(Unit) {
                cfg = graph.widgets.configFor(appWidgetId)
                timers = graph.repo.getAll()
            }
            TaskPulseTheme(settings?.themeMode ?: com.taskpulse.timer.data.model.ThemeMode.SYSTEM, settings?.dynamicColor ?: true) {
                val c = cfg
                if (c != null) ConfigScreen(c, timers, onChange = { cfg = it }, onSave = { save(it) }, onCancel = { finish() })
            }
        }
    }

    private fun save(cfg: WidgetConfigEntity) {
        val graph = applicationContext.graph
        lifecycleScope.launch {
            graph.widgets.save(cfg)
            graph.widgets.update(appWidgetId, graph.repo.getAll())
            setResult(Activity.RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId))
            finish()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ConfigScreen(
    cfg: WidgetConfigEntity,
    timers: List<TimerWithRequirements>,
    onChange: (WidgetConfigEntity) -> Unit,
    onSave: (WidgetConfigEntity) -> Unit,
    onCancel: () -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Customize widget") },
                actions = {
                    TextButton(onClick = onCancel) { Text("Cancel") }
                    TextButton(onClick = { onSave(cfg) }) { Text("Save") }
                }
            )
        }
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            Preview(cfg, WidgetUpdater.pick(cfg, timers))

            SectionHeader("Timer")
            val choices: List<Long?> = listOf<Long?>(null) + timers.map { it.id }
            Dropdown("Show", choices, cfg.timerId, { id ->
                if (id == null) "Most urgent live timer (auto)" else timers.firstOrNull { it.id == id }?.timer?.title ?: "Timer #$id"
            }, { onChange(cfg.copy(timerId = it)) })

            SectionHeader("Background")
            SwitchRow("Gradient", cfg.gradient, { onChange(cfg.copy(gradient = it)) })
            ColorPickerRow(if (cfg.gradient) "Start color" else "Color", cfg.bgStartColor) { onChange(cfg.copy(bgStartColor = it)) }
            if (cfg.gradient) ColorPickerRow("End color", cfg.bgEndColor) { onChange(cfg.copy(bgEndColor = it)) }
            SliderRow("Opacity", cfg.opacity, 0f..1f, "${(cfg.opacity * 100).toInt()}%", { onChange(cfg.copy(opacity = it)) })
            SliderRow("Corner radius", cfg.cornerRadiusDp, 0f..40f, "${cfg.cornerRadiusDp.toInt()} dp", { onChange(cfg.copy(cornerRadiusDp = it)) })
            SliderRow("Border thickness", cfg.borderWidthDp, 0f..6f, "%.1f dp".format(cfg.borderWidthDp), { onChange(cfg.copy(borderWidthDp = it)) })
            if (cfg.borderWidthDp > 0f) ColorPickerRow("Border color", cfg.borderColor) { onChange(cfg.copy(borderColor = it)) }

            SectionHeader("Text & digits")
            Dropdown("Typography", WidgetFont.entries, cfg.font, { it.label }, { onChange(cfg.copy(font = it)) })
            SliderRow("Digit size", cfg.digitScale, 0.6f..1.8f, "×%.2f".format(cfg.digitScale), { onChange(cfg.copy(digitScale = it)) })
            ColorPickerRow("Text color", cfg.textColor) { onChange(cfg.copy(textColor = it)) }
            ColorPickerRow("Accent color", cfg.accentColor) { onChange(cfg.copy(accentColor = it)) }

            SectionHeader("Progress style")
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                ProgressStyle.entries.forEachIndexed { i, style ->
                    SegmentedButton(
                        selected = cfg.progressStyle == style,
                        onClick = { onChange(cfg.copy(progressStyle = style)) },
                        shape = SegmentedButtonDefaults.itemShape(i, ProgressStyle.entries.size)
                    ) { Text(style.label) }
                }
            }

            SectionHeader("Visible elements")
            SwitchRow("Title", cfg.showTitle, { onChange(cfg.copy(showTitle = it)) })
            SwitchRow("Time created", cfg.showCreated, { onChange(cfg.copy(showCreated = it)) })
            SwitchRow("Source icon & button", cfg.showSource, { onChange(cfg.copy(showSource = it)) })
            SwitchRow("Outsource button", cfg.showOutsource, { onChange(cfg.copy(showOutsource = it)) })
            SwitchRow("Requirement chips / checklist", cfg.showRequirements, { onChange(cfg.copy(showRequirements = it)) })
            SwitchRow("+5m / +10m buttons", cfg.showQuickAdd, { onChange(cfg.copy(showQuickAdd = it)) })
            SwitchRow("Done button", cfg.showComplete, { onChange(cfg.copy(showComplete = it)) })
            SwitchRow("Notification / bubble toggles (4x3+)", cfg.showToggles, { onChange(cfg.copy(showToggles = it)) })
            SwitchRow("Task metadata line (4x3+)", cfg.showMeta, { onChange(cfg.copy(showMeta = it)) })

            Spacer(Modifier.height(16.dp))
            Button(onClick = { onSave(cfg) }, modifier = Modifier.fillMaxWidth()) { Text("Save widget") }
            Spacer(Modifier.height(32.dp))
        }
    }
}

@Composable
private fun Preview(cfg: WidgetConfigEntity, t: TimerWithRequirements?) {
    val alpha = cfg.opacity
    val start = Color(cfg.bgStartColor).copy(alpha = alpha)
    val end = Color(if (cfg.gradient) cfg.bgEndColor else cfg.bgStartColor).copy(alpha = alpha)
    val shape = RoundedCornerShape(cfg.cornerRadiusDp.dp)
    val text = Color(cfg.textColor)
    val family = when (cfg.font) {
        WidgetFont.SANS -> FontFamily.SansSerif
        WidgetFont.CONDENSED -> FontFamily.SansSerif
        WidgetFont.MONO -> FontFamily.Monospace
        WidgetFont.SERIF -> FontFamily.Serif
    }
    Box(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp)
            .background(Color(0xFF3A4A55), RoundedCornerShape(16.dp))
            .padding(20.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .background(Brush.linearGradient(listOf(start, end)), shape)
                .border(cfg.borderWidthDp.dp, if (cfg.borderWidthDp > 0) Color(cfg.borderColor) else Color.Transparent, shape)
                .padding(14.dp)
        ) {
            if (cfg.showTitle) Text(t?.timer?.title ?: "Sample task", color = text, fontWeight = FontWeight.Bold, fontFamily = family)
            Text(
                com.taskpulse.timer.util.TimeFmt.clock(t?.timer?.remainingAt(System.currentTimeMillis()) ?: 24 * 60_000L + 59_000L),
                color = text, fontSize = (34 * cfg.digitScale).sp, fontFamily = family, fontWeight = FontWeight.Medium
            )
            if (cfg.progressStyle != ProgressStyle.MINIMAL) {
                LinearProgressIndicator(
                    progress = { 1f - (t?.timer?.progressAt(System.currentTimeMillis()) ?: 0.3f) },
                    color = Color(cfg.accentColor),
                    trackColor = text.copy(alpha = 0.25f),
                    modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("▶", color = text)
                if (cfg.showQuickAdd) { Text("+5m", color = text); Text("+10m", color = text) }
                if (cfg.showComplete) Text("✓", color = text)
                if (cfg.showOutsource) Text("✦", color = Color(cfg.accentColor))
            }
        }
    }
    Text("Approximate preview — the real widget adapts its layout to its size.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
