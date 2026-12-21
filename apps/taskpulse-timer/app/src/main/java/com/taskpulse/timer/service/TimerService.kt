package com.taskpulse.timer.service

import android.app.Notification
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.taskpulse.timer.AppGraph
import com.taskpulse.timer.data.db.TimerWithRequirements
import com.taskpulse.timer.data.model.TimerStatus
import com.taskpulse.timer.data.prefs.AppSettings
import com.taskpulse.timer.graph
import com.taskpulse.timer.overlay.OverlayController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

/**
 * Foreground service (type specialUse) that exists only while a timer is running, or while a paused
 * timer's bubble is on screen. It:
 *  - ticks once per second to fire "time remaining" thresholds and expiry,
 *  - polls the foreground app every 2 s for source-app triggers,
 *  - refreshes widgets every 30 s (digits tick natively via Chronometer; this redraws progress),
 *  - re-checks linked notes every 30 s,
 *  - hosts the floating bubble overlay.
 */
class TimerService : LifecycleService() {

    companion object {
        private const val TAG = "TimerService"

        @Volatile var currentForegroundId: Int? = null
            private set

        @Volatile private var instance: TimerService? = null

        fun shouldRun(context: Context, timers: List<TimerWithRequirements>): Boolean =
            timers.any { it.timer.status == TimerStatus.ACTIVE } ||
                (Settings.canDrawOverlays(context) &&
                    timers.any { it.timer.status == TimerStatus.PAUSED && it.timer.bubbleEnabled })

        fun start(context: Context) {
            val live = instance
            if (live != null && !live.stopping) return
            try {
                ContextCompat.startForegroundService(context, Intent(context, TimerService::class.java))
            } catch (e: Exception) {
                // ForegroundServiceStartNotAllowedException (Android 12+) when started from the
                // background without an exemption. Exact alarms still expire the timer on time.
                Log.w(TAG, "Could not start timer service", e)
            }
        }

        fun stop(context: Context) {
            val live = instance ?: return
            live.stopping = true
            context.stopService(Intent(context, TimerService::class.java))
        }
    }

    @Volatile private var stopping = false
    @Volatile private var snapshot: List<TimerWithRequirements> = emptyList()
    private lateinit var graph: AppGraph
    private lateinit var overlay: OverlayController
    private lateinit var foregroundMonitor: ForegroundAppMonitor
    private var settings: AppSettings = AppSettings()

    override fun onCreate() {
        super.onCreate()
        instance = this
        graph = applicationContext.graph
        overlay = OverlayController(this, graph)
        foregroundMonitor = ForegroundAppMonitor(this)

        lifecycleScope.launch {
            combine(graph.repo.observeAll(), graph.settings.flow) { t, s -> t to s }
                .collect { (timers, s) -> onSnapshot(timers, s) }
        }
        lifecycleScope.launch(Dispatchers.Default) { tickLoop() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        stopping = false
        val timers = snapshot.ifEmpty { runBlocking(Dispatchers.IO) { graph.repo.getAll() } }
        snapshot = timers
        if (!ensureForeground(timers)) return START_NOT_STICKY
        if (!shouldRun(this, timers)) stopSelfSafely()
        return START_STICKY
    }

    private fun onSnapshot(timers: List<TimerWithRequirements>, s: AppSettings) {
        snapshot = timers
        settings = s
        if (!shouldRun(this, timers)) {
            stopSelfSafely()
            return
        }
        ensureForeground(timers)
        overlay.update(timers, s)
    }

    /** Promotes the most relevant shade timer to be the foreground notification. */
    private fun ensureForeground(timers: List<TimerWithRequirements>): Boolean {
        val nc = graph.notifications
        val primary = timers.firstOrNull { it.timer.status == TimerStatus.ACTIVE && nc.wantsLive(it) }
            ?: timers.firstOrNull { nc.wantsLive(it) }
        val (id, notification: Notification) = if (primary != null) {
            NotificationController.liveId(primary.id) to nc.buildLive(primary)
        } else {
            NotificationController.SERVICE_NOTIFICATION_ID to
                nc.buildServiceSummary(timers.count { it.timer.status == TimerStatus.ACTIVE }.coerceAtLeast(1))
        }
        return try {
            val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
            ServiceCompat.startForeground(this, id, notification, type)
            val old = currentForegroundId
            currentForegroundId = id
            if (old != null && old != id && old !in nc.desiredLiveIds(timers)) nc.cancel(old)
            true
        } catch (e: Exception) {
            Log.e(TAG, "startForeground failed", e)
            stopSelfSafely()
            false
        }
    }

    private suspend fun tickLoop() {
        var n = 0L
        while (lifecycleScope.isActive) {
            runCatching { graph.controller.tick() }.onFailure { Log.e(TAG, "tick failed", it) }
            if (n % 2 == 0L) {
                runCatching {
                    foregroundMonitor.poll(snapshot).forEach { graph.engine.dispatch(it) }
                }.onFailure { Log.e(TAG, "foreground poll failed", it) }
            }
            if (n > 0 && n % 30 == 0L) runCatching { graph.surfaces.refreshWidgets() }
            if (n % 30 == 15L) runCatching { graph.controller.pollNotes(liveOnly = true) }
            n++
            delay(1000 - System.currentTimeMillis() % 1000)
        }
    }

    private fun stopSelfSafely() {
        stopping = true
        stopSelf()
    }

    override fun onDestroy() {
        instance = null
        overlay.removeAll()
        val fg = currentForegroundId
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_DETACH)
        currentForegroundId = null
        if (fg != null) {
            val desired = graph.notifications.desiredLiveIds(snapshot)
            if (fg !in desired) graph.notifications.cancel(fg)
        }
        // Re-post paused timers so their (now detached) notifications show the latest state.
        graph.appScope.launch {
            withContext(Dispatchers.Default) {
                graph.notifications.refresh(graph.repo.getAll(), null)
            }
        }
        super.onDestroy()
    }
}
