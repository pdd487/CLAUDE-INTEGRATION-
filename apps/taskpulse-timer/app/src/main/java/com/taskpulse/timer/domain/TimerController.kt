package com.taskpulse.timer.domain

import android.content.Context
import com.taskpulse.timer.data.db.RequirementEntity
import com.taskpulse.timer.data.db.TimerEntity
import com.taskpulse.timer.data.db.TimerWithRequirements
import com.taskpulse.timer.data.model.AiTarget
import com.taskpulse.timer.data.model.AlertMode
import com.taskpulse.timer.data.model.SourceType
import com.taskpulse.timer.data.model.TimerStatus
import com.taskpulse.timer.data.prefs.SettingsRepository
import com.taskpulse.timer.data.repo.TimerRepository
import com.taskpulse.timer.domain.automation.AutomationEngine
import com.taskpulse.timer.domain.automation.AutomationEvent
import com.taskpulse.timer.domain.automation.TriggerType
import com.taskpulse.timer.notes.ExternalChange
import com.taskpulse.timer.notes.NoteResult
import com.taskpulse.timer.notes.NoteSyncManager
import com.taskpulse.timer.service.AlarmScheduler
import com.taskpulse.timer.service.AlertPlayer
import com.taskpulse.timer.service.NotificationController
import com.taskpulse.timer.service.SurfaceCoordinator
import com.taskpulse.timer.util.TimeFmt
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class RequirementDraft(val label: String, val done: Boolean = false, val link: String = "")

data class TimerDraft(
    val id: Long = 0,
    val title: String = "",
    val reason: String = "",
    val notes: String = "",
    val durationMs: Long = 25 * 60_000L,
    val sourceType: SourceType = SourceType.NONE,
    val sourceValue: String = "",
    val sourceLabel: String = "",
    val outsourceable: Boolean = false,
    val aiTarget: AiTarget = AiTarget.EITHER,
    val notificationEnabled: Boolean = true,
    val bubbleEnabled: Boolean = false,
    val alertMode: AlertMode = AlertMode.ALERT_ON_COMPLETE,
    val soundUri: String? = null,
    val vibrate: Boolean = true,
    val requirements: List<RequirementDraft> = emptyList(),
    val startNow: Boolean = true,
)

fun TimerWithRequirements.toDraft(): TimerDraft = TimerDraft(
    id = timer.id,
    title = timer.title,
    reason = timer.reason,
    notes = timer.notes,
    durationMs = timer.durationMs,
    sourceType = timer.sourceType,
    sourceValue = timer.sourceValue,
    sourceLabel = timer.sourceLabel,
    outsourceable = timer.outsourceable,
    aiTarget = timer.aiTarget,
    notificationEnabled = timer.notificationEnabled,
    bubbleEnabled = timer.bubbleEnabled,
    alertMode = timer.alertMode,
    soundUri = timer.soundUri,
    vibrate = timer.vibrate,
    requirements = requirements.map { RequirementDraft(it.label, it.done, it.link) },
    startNow = false,
)

/**
 * The single entry point for changing timers. Every mutation: writes Room → fires automation
 * events → keeps the linked note in sync → reschedules alarms → refreshes notification, widget,
 * service and bubble.
 */
class TimerController(
    private val context: Context,
    private val repo: TimerRepository,
    private val settings: SettingsRepository,
    private val alarms: AlarmScheduler,
    private val surfaces: SurfaceCoordinator,
    private val notes: NoteSyncManager,
    private val notifications: NotificationController,
    private val alerts: AlertPlayer,
    engineProvider: () -> AutomationEngine,
) {
    private val engine by lazy(engineProvider)
    private val tickMutex = Mutex()

    // ------------------------------------------------------------------ create / edit

    suspend fun create(draft: TimerDraft): Long {
        val now = System.currentTimeMillis()
        val duration = draft.durationMs.coerceAtLeast(1_000)
        val entity = TimerEntity(
            title = draft.title.trim().ifEmpty { "Untitled task" },
            reason = draft.reason.trim(),
            notes = draft.notes.trim(),
            durationMs = duration,
            remainingMs = duration,
            createdAt = now,
            sourceType = draft.sourceType,
            sourceValue = draft.sourceValue.trim(),
            sourceLabel = draft.sourceLabel.trim(),
            outsourceable = draft.outsourceable,
            aiTarget = draft.aiTarget,
            notificationEnabled = draft.notificationEnabled,
            bubbleEnabled = draft.bubbleEnabled,
            alertMode = draft.alertMode,
            soundUri = draft.soundUri,
            vibrate = draft.vibrate,
        )
        val id = repo.insert(entity, draft.requirements.toEntities())
        repo.log("timer", "Created \"${entity.title}\" (${TimeFmt.human(duration)})", id)
        dispatch(TriggerType.TIMER_CREATED, id)
        if (draft.outsourceable) dispatch(TriggerType.MARKED_OUTSOURCEABLE, id)
        if (draft.startNow) start(id) else afterChange(id)
        return id
    }

    suspend fun update(draft: TimerDraft) {
        val before = repo.getTimer(draft.id) ?: return
        val duration = draft.durationMs.coerceAtLeast(1_000)
        repo.mutate(draft.id) { t ->
            val durationDelta = duration - t.durationMs
            val (remaining, end) = when (t.status) {
                TimerStatus.ACTIVE -> t.remainingMs to t.endAtEpochMs?.plus(durationDelta)
                TimerStatus.PAUSED -> (t.remainingMs + durationDelta).coerceAtLeast(1_000) to null
                TimerStatus.READY -> duration to null
                else -> t.remainingMs to t.endAtEpochMs
            }
            t.copy(
                title = draft.title.trim().ifEmpty { t.title },
                reason = draft.reason.trim(),
                notes = draft.notes.trim(),
                durationMs = duration,
                remainingMs = remaining,
                endAtEpochMs = end,
                sourceType = draft.sourceType,
                sourceValue = draft.sourceValue.trim(),
                sourceLabel = draft.sourceLabel.trim(),
                outsourceable = draft.outsourceable,
                aiTarget = draft.aiTarget,
                notificationEnabled = draft.notificationEnabled,
                bubbleEnabled = draft.bubbleEnabled,
                alertMode = draft.alertMode,
                soundUri = draft.soundUri,
                vibrate = draft.vibrate,
                firedThresholds = if (durationDelta != 0L) "" else t.firedThresholds,
                urgencyColor = if (durationDelta > 0) null else t.urgencyColor,
            )
        }
        repo.replaceRequirements(draft.id, draft.requirements.toEntities())
        repo.log("timer", "Edited \"${draft.title}\"", draft.id)
        if (draft.outsourceable && !before.outsourceable) dispatch(TriggerType.MARKED_OUTSOURCEABLE, draft.id)
        afterChange(draft.id)
    }

    suspend fun delete(id: Long) {
        alarms.cancel(id)
        notifications.cancelAlertsFor(id)
        notifications.cancel(NotificationController.liveId(id))
        val title = repo.getTimer(id)?.title
        repo.delete(id)
        repo.log("timer", "Deleted \"${title ?: id}\"", null)
        refreshEverything()
    }

    suspend fun duplicate(id: Long): Long? {
        val t = repo.get(id) ?: return null
        return create(t.toDraft().copy(id = 0, title = t.timer.title + " (copy)", startNow = false,
            requirements = t.requirements.map { RequirementDraft(it.label, false, it.link) }))
    }

    // ------------------------------------------------------------------ run state

    suspend fun start(id: Long) {
        val now = System.currentTimeMillis()
        val before = repo.getTimer(id) ?: return
        when (before.status) {
            TimerStatus.ACTIVE -> return
            TimerStatus.PAUSED -> return resume(id)
            else -> Unit
        }
        val fresh = before.status != TimerStatus.READY
        repo.mutate(id) { t ->
            val remaining = if (fresh) t.durationMs else t.remainingMs.coerceAtLeast(1_000)
            t.copy(
                status = TimerStatus.ACTIVE,
                remainingMs = remaining,
                endAtEpochMs = now + remaining,
                startedAt = now,
                finishedAt = null,
                firedThresholds = "",
                urgencyColor = null,
            )
        }
        notifications.cancelAlertsFor(id)
        repo.log("timer", "Started \"${before.title}\"", id)
        dispatch(TriggerType.TIMER_STARTED, id)
        afterChange(id, pullNoteFirst = true)
    }

    suspend fun pause(id: Long) {
        val now = System.currentTimeMillis()
        val updated = repo.mutate(id) { t ->
            if (t.status != TimerStatus.ACTIVE) t
            else t.copy(status = TimerStatus.PAUSED, remainingMs = t.remainingAt(now), endAtEpochMs = null)
        } ?: return
        if (updated.status != TimerStatus.PAUSED) return
        repo.log("timer", "Paused \"${updated.title}\" at ${TimeFmt.clock(updated.remainingMs)}", id)
        dispatch(TriggerType.TIMER_PAUSED, id)
        afterChange(id)
    }

    suspend fun resume(id: Long) {
        val now = System.currentTimeMillis()
        val updated = repo.mutate(id) { t ->
            if (t.status != TimerStatus.PAUSED) t
            else t.copy(status = TimerStatus.ACTIVE, endAtEpochMs = now + t.remainingMs.coerceAtLeast(1_000))
        } ?: return
        if (updated.status != TimerStatus.ACTIVE) return
        repo.log("timer", "Resumed \"${updated.title}\"", id)
        dispatch(TriggerType.TIMER_RESUMED, id)
        afterChange(id, pullNoteFirst = true)
    }

    suspend fun toggle(id: Long) {
        when (repo.getTimer(id)?.status) {
            TimerStatus.ACTIVE -> pause(id)
            TimerStatus.PAUSED -> resume(id)
            null -> Unit
            else -> start(id)
        }
    }

    /**
     * Adds time. On a finished/expired timer this restarts it with [minutes] left (snooze).
     * Thresholds now above the remaining time are re-armed so urgency rules can fire again.
     */
    suspend fun addTime(id: Long, minutes: Int, fromAutomation: Boolean = false) {
        val add = minutes * 60_000L
        val now = System.currentTimeMillis()
        val before = repo.getTimer(id) ?: return
        val restarted = before.status.isFinished
        val updated = repo.mutate(id) { t ->
            when (t.status) {
                TimerStatus.ACTIVE -> {
                    val end = (t.endAtEpochMs ?: now) + add
                    t.copy(endAtEpochMs = end, durationMs = t.durationMs + add, firedThresholds = "", urgencyColor = null)
                }
                TimerStatus.PAUSED, TimerStatus.READY ->
                    t.copy(remainingMs = t.remainingMs + add, durationMs = t.durationMs + add, firedThresholds = "", urgencyColor = null)
                else -> t.copy(
                    status = TimerStatus.ACTIVE,
                    remainingMs = add,
                    endAtEpochMs = now + add,
                    durationMs = t.durationMs + add,
                    finishedAt = null,
                    firedThresholds = "",
                    urgencyColor = null,
                )
            }
        } ?: return
        if (restarted) notifications.cancelAlertsFor(id)
        repo.log(
            "timer",
            "${if (fromAutomation) "Snooze" else "Added"} +${minutes}m to \"${updated.title}\"" +
                if (restarted) " (restarted)" else "",
            id
        )
        if (restarted) dispatch(TriggerType.TIMER_STARTED, id)
        afterChange(id)
    }

    suspend fun complete(id: Long) = finish(id, TimerStatus.COMPLETED)

    suspend fun markOutsourced(id: Long) = finish(id, TimerStatus.OUTSOURCED)

    suspend fun recordOutsourced(id: Long, target: AiTarget) {
        repo.mutate(id) { it.copy(outsourcedAt = System.currentTimeMillis()) }
        repo.log("outsource", "Prompt sent to ${target.label}", id)
    }

    suspend fun reset(id: Long) {
        repo.mutate(id) { t ->
            t.copy(status = TimerStatus.READY, remainingMs = t.durationMs, endAtEpochMs = null,
                finishedAt = null, firedThresholds = "", urgencyColor = null)
        } ?: return
        notifications.cancelAlertsFor(id)
        repo.log("timer", "Reset", id)
        afterChange(id)
    }

    private suspend fun finish(id: Long, status: TimerStatus) {
        val now = System.currentTimeMillis()
        val before = repo.getTimer(id) ?: return
        if (before.status.isFinished && before.status == status) return
        val updated = repo.mutate(id) { t ->
            t.copy(status = status, remainingMs = if (status == TimerStatus.EXPIRED) 0 else t.remainingAt(now),
                endAtEpochMs = null, finishedAt = now)
        } ?: return
        alarms.cancel(id)
        notifications.cancel(NotificationController.liveId(id))
        repo.log("timer", "\"${updated.title}\" ${status.label.lowercase()} at ${TimeFmt.readable(now)}", id)
        val full = repo.get(id)
        if (full != null && status == TimerStatus.EXPIRED && updated.alertMode == AlertMode.ALERT_ON_COMPLETE) {
            notifications.showCompletionAlert(full)
            alerts.playSound(updated.soundUri)
            if (updated.vibrate) alerts.vibrate()
        } else {
            notifications.cancelAlertsFor(id)
        }
        if (status == TimerStatus.EXPIRED) {
            val fired = before.firedSet()
            if (0 !in fired) {
                repo.mutate(id) { it.copy(firedThresholds = (fired + 0).joinToString(",")) }
                engine.dispatch(AutomationEvent(TriggerType.TIME_REMAINING, id, minutes = 0))
            }
        }
        dispatch(TriggerType.TIMER_COMPLETED, id)
        afterChange(id)
    }

    // ------------------------------------------------------------------ flags & checklist

    suspend fun setNotificationEnabled(id: Long, enabled: Boolean) {
        repo.mutate(id) { it.copy(notificationEnabled = enabled) } ?: return
        afterChange(id, writeNote = false)
    }

    suspend fun setBubbleEnabled(id: Long, enabled: Boolean) {
        repo.mutate(id) { it.copy(bubbleEnabled = enabled) } ?: return
        afterChange(id, writeNote = false)
    }

    suspend fun toggleNotification(id: Long) {
        val t = repo.getTimer(id) ?: return
        setNotificationEnabled(id, !t.notificationEnabled)
    }

    suspend fun toggleBubble(id: Long) {
        val t = repo.getTimer(id) ?: return
        setBubbleEnabled(id, !t.bubbleEnabled)
    }

    suspend fun setOutsourceable(id: Long, value: Boolean) {
        val before = repo.getTimer(id) ?: return
        repo.mutate(id) { it.copy(outsourceable = value) }
        if (value && !before.outsourceable) dispatch(TriggerType.MARKED_OUTSOURCEABLE, id)
        afterChange(id)
    }

    suspend fun setUrgency(id: Long, color: Int?) {
        repo.mutate(id) { it.copy(urgencyColor = color) } ?: return
        afterChange(id, writeNote = false)
    }

    suspend fun toggleRequirement(requirementId: Long) {
        val req = repo.getRequirement(requirementId) ?: return
        repo.updateRequirement(req.copy(done = !req.done))
        repo.log("checklist", "${if (req.done) "Unchecked" else "Checked"} \"${req.label}\"", req.timerId)
        afterChange(req.timerId)
    }

    // ------------------------------------------------------------------ ticking

    /** Fires threshold events and expires finished timers. Called every second by the service. */
    suspend fun tick(now: Long = System.currentTimeMillis()) = tickMutex.withLock {
        val active = repo.withStatus(TimerStatus.ACTIVE)
        if (active.isEmpty()) return@withLock
        val thresholds = engine.thresholdMinutes().filter { it > 0 }.sortedDescending()
        for (t in active) {
            val remaining = t.timer.remainingAt(now)
            val fired = t.timer.firedSet()
            val due = thresholds.filter { it !in fired && remaining <= it * 60_000L }
            if (due.isNotEmpty()) {
                repo.mutate(t.id) { it.copy(firedThresholds = (it.firedSet() + due).joinToString(",")) }
                for (m in due) {
                    repo.log("threshold", "${m} min left on \"${t.timer.title}\"", t.id)
                    engine.dispatch(AutomationEvent(TriggerType.TIME_REMAINING, t.id, minutes = m))
                }
            }
            if (remaining <= 0) finish(t.id, TimerStatus.EXPIRED)
        }
    }

    /** Alarm / boot entry point: catch up on anything due, then reschedule and refresh. */
    suspend fun onAlarm() {
        tick()
        refreshEverything()
    }

    // ------------------------------------------------------------------ notes

    /** Creates/updates the note now (Sync button, SYNC_NOTE action). */
    suspend fun writeNote(id: Long, create: Boolean = true): NoteResult {
        val result = notes.write(id, create)
        when (result) {
            is NoteResult.Written -> {
                result.external?.let { onExternalChange(id, it) }
            }
            NoteResult.NoFolder -> if (create) repo.log("note", "Note skipped — choose a notes folder in Settings", id)
            is NoteResult.Failed -> repo.log("note", "Note sync failed: ${result.message}", id)
            else -> Unit
        }
        return result
    }

    /** Pulls external edits for timers with notes. */
    suspend fun pollNotes(liveOnly: Boolean) {
        val targets = repo.withNotes().filter { !liveOnly || it.status.isLive }
        for (t in targets) {
            val result = notes.pull(t.id)
            if (result is NoteResult.Pulled && result.external.anyChange) {
                onExternalChange(t.id, result.external)
                afterChange(t.id, writeNote = false)
            }
        }
    }

    private suspend fun onExternalChange(id: Long, change: ExternalChange) {
        dispatch(TriggerType.NOTE_MODIFIED_EXTERNALLY, id)
        if (change.checklistChanged) dispatch(TriggerType.CHECKLIST_UPDATED_EXTERNALLY, id)
        if (change.outsourceableBecameTrue) dispatch(TriggerType.MARKED_OUTSOURCEABLE, id)
    }

    /** App came to the foreground: catch up timers, pull note edits, redraw everything. */
    suspend fun onAppForeground() {
        tick()
        pollNotes(liveOnly = false)
        refreshEverything()
    }

    // ------------------------------------------------------------------ plumbing

    private suspend fun dispatch(type: TriggerType, id: Long) = engine.dispatch(AutomationEvent(type, id))

    private suspend fun afterChange(id: Long, writeNote: Boolean = true, pullNoteFirst: Boolean = false) {
        if (pullNoteFirst) {
            val pulled = notes.pull(id)
            if (pulled is NoteResult.Pulled && pulled.external.anyChange) onExternalChange(id, pulled.external)
        }
        if (writeNote) {
            val t = repo.getTimer(id)
            if (t?.noteUri != null && settings.current().autoSyncNotes) writeNote(id, create = true)
        }
        refreshEverything()
    }

    suspend fun refreshEverything() {
        alarms.rescheduleAll(repo.getAll(), engine.thresholdMinutes())
        surfaces.refresh()
    }

    private fun List<RequirementDraft>.toEntities(): List<RequirementEntity> =
        filter { it.label.isNotBlank() }.mapIndexed { i, r ->
            RequirementEntity(timerId = 0, position = i, label = r.label.trim(), done = r.done, link = r.link.trim())
        }
}
