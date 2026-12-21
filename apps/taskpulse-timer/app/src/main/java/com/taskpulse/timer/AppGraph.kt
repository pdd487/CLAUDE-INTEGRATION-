package com.taskpulse.timer

import android.app.Application
import android.content.Context
import com.taskpulse.timer.data.db.AppDatabase
import com.taskpulse.timer.data.prefs.SettingsRepository
import com.taskpulse.timer.data.repo.RuleRepository
import com.taskpulse.timer.data.repo.TimerRepository
import com.taskpulse.timer.domain.TimerController
import com.taskpulse.timer.domain.automation.ActionExecutor
import com.taskpulse.timer.domain.automation.AutomationEngine
import com.taskpulse.timer.feedback.FeedbackRepository
import com.taskpulse.timer.notes.NoteSyncManager
import com.taskpulse.timer.service.AlarmScheduler
import com.taskpulse.timer.service.AlertPlayer
import com.taskpulse.timer.service.NotificationController
import com.taskpulse.timer.service.SurfaceCoordinator
import com.taskpulse.timer.widget.WidgetUpdater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** Hand-rolled dependency graph; one instance per process, owned by [TaskPulseApp]. */
class AppGraph(app: Application) {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val db: AppDatabase = AppDatabase.build(app)
    val settings = SettingsRepository(app)
    val repo = TimerRepository(db)
    val rules = RuleRepository(db)
    val notifications = NotificationController(app)
    val widgets = WidgetUpdater(app, db.widgetDao())
    val surfaces = SurfaceCoordinator(app, repo, notifications, widgets)
    val alarms = AlarmScheduler(app)
    val alerts = AlertPlayer(app)
    val notes = NoteSyncManager(app, repo, settings)
    val feedback = FeedbackRepository(app, db.feedbackDao(), notes)

    val engine: AutomationEngine by lazy { AutomationEngine(app, rules, repo, appScope) { executor } }
    val executor: ActionExecutor by lazy { ActionExecutor(app, this) }
    val controller: TimerController by lazy {
        TimerController(app, repo, settings, alarms, surfaces, notes, notifications, alerts) { engine }
    }
}

val Context.graph: AppGraph get() = (applicationContext as TaskPulseApp).graph
