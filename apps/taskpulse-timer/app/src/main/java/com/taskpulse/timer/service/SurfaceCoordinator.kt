package com.taskpulse.timer.service

import android.content.Context
import com.taskpulse.timer.data.repo.TimerRepository
import com.taskpulse.timer.widget.WidgetUpdater
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Brings every surface in line with the database after a change: shade notifications, home-screen
 * widgets, and the foreground service (which in turn owns the bubble overlay).
 */
class SurfaceCoordinator(
    private val context: Context,
    private val repo: TimerRepository,
    private val notifications: NotificationController,
    private val widgets: WidgetUpdater,
) {
    private val mutex = Mutex()

    suspend fun refresh() = mutex.withLock {
        val timers = repo.getAll()
        notifications.refresh(timers, TimerService.currentForegroundId)
        widgets.updateAll(timers)
        if (TimerService.shouldRun(context, timers)) TimerService.start(context) else TimerService.stop(context)
    }

    suspend fun refreshWidgets() = mutex.withLock {
        widgets.updateAll(repo.getAll())
    }
}
