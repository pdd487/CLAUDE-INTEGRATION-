package com.taskpulse.timer.domain.automation

import android.content.Context
import android.provider.Settings
import com.taskpulse.timer.AppGraph
import com.taskpulse.timer.launch.Targets
import com.taskpulse.timer.outsource.OutsourceLauncher
import com.taskpulse.timer.outsource.PromptBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Performs THEN actions. Actions never fire trigger events themselves, which keeps chains finite. */
class ActionExecutor(private val context: Context, private val graph: AppGraph) {

    private val controller get() = graph.controller
    private val repo get() = graph.repo

    suspend fun execute(action: Action, timerId: Long?, event: AutomationEvent) {
        when (action.type) {
            ActionType.SET_NOTIFICATION -> timerId?.let { controller.setNotificationEnabled(it, action.bool) }
            ActionType.SET_BUBBLE -> timerId?.let { controller.setBubbleEnabled(it, action.bool) }
            ActionType.SET_URGENCY_COLOR -> timerId?.let { controller.setUrgency(it, action.color) }
            ActionType.CLEAR_URGENCY -> timerId?.let { controller.setUrgency(it, null) }
            ActionType.SYNC_NOTE -> timerId?.let { controller.writeNote(it, create = true) }
            ActionType.COPY_OUTSOURCE_PROMPT -> timerId?.let { id ->
                val prompt = buildPrompt(id) ?: return
                withContext(Dispatchers.Main) { OutsourceLauncher.copy(context, prompt) }
                repo.log("outsource", "Outsource prompt copied to clipboard", id)
            }
            ActionType.NOTIFY_OUTSOURCE -> timerId?.let { id ->
                repo.get(id)?.let { graph.notifications.showOutsourceAlert(it) }
            }
            ActionType.LAUNCH_SOURCE -> timerId?.let { id ->
                val t = repo.getTimer(id) ?: return
                if (!t.hasSource) return
                launchOrNotify(
                    link = Targets.canonical(t.sourceType, t.sourceValue),
                    title = "Open source for \"${t.title}\"",
                    timerId = id,
                )
            }
            ActionType.LAUNCH_REQUIREMENT -> timerId?.let { id ->
                val t = repo.get(id) ?: return
                val req = t.requirements.getOrNull(action.index - 1) ?: return
                if (req.link.isBlank()) return
                launchOrNotify(req.link, "Open \"${req.label}\"", id)
            }
            ActionType.PLAY_SOUND -> graph.alerts.playSound(timerId?.let { repo.getTimer(it)?.soundUri })
            ActionType.VIBRATE -> graph.alerts.vibrate()
            ActionType.ADD_SNOOZE -> timerId?.let { controller.addTime(it, action.minutes.coerceAtLeast(1), fromAutomation = true) }
            ActionType.LOG_EVENT -> repo.log(
                "automation",
                action.text.ifBlank { "Event ${event.type.label}" } + " @ " +
                    com.taskpulse.timer.util.TimeFmt.readable(event.at),
                timerId
            )
            ActionType.REFRESH_SURFACES -> controller.refreshEverything()
            ActionType.SHOW_ALERT -> {
                val title = timerId?.let { repo.getTimer(it)?.title } ?: "TaskPulse"
                graph.notifications.showInfo(title, action.text.ifBlank { event.type.label }, timerId)
            }
        }
    }

    private suspend fun buildPrompt(timerId: Long): String? {
        val t = repo.get(timerId) ?: return null
        val template = graph.settings.current().outsourceTemplate
        return PromptBuilder.build(template, t, OutsourceLauncher.sourceLine(context, t))
    }

    /**
     * Android blocks background activity starts unless the app holds "display over other apps".
     * With it we launch directly; without it we post a one-tap notification instead.
     */
    private suspend fun launchOrNotify(link: String, title: String, timerId: Long) {
        val launched = if (Settings.canDrawOverlays(context)) {
            withContext(Dispatchers.Main) { Targets.launch(context, Targets.intentForLink(context, link)) }
        } else false
        if (!launched) graph.notifications.showInfo(title, "Tap to open $link", timerId, link)
    }
}
