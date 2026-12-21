package com.taskpulse.timer.service

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.taskpulse.timer.R
import com.taskpulse.timer.data.db.TimerWithRequirements
import com.taskpulse.timer.data.model.AiTarget
import com.taskpulse.timer.data.model.TimerStatus
import com.taskpulse.timer.util.TimeFmt
import java.util.concurrent.ConcurrentHashMap

/**
 * Notification-shade timers and alerts. The live notification uses the platform Chronometer
 * (setUsesChronometer + countdown) so it ticks every second with zero app wakeups; it is only
 * re-posted on state changes.
 */
class NotificationController(private val context: Context) {

    companion object {
        const val CH_LIVE = "timer_live"
        const val CH_SERVICE = "timer_service"
        const val CH_ALERTS = "timer_alerts"
        const val CH_OUTSOURCE = "outsource_alerts"
        const val CH_AUTOMATION = "automation"

        const val SERVICE_NOTIFICATION_ID = 1

        fun liveId(timerId: Long) = 10_000 + (timerId % 100_000).toInt()
        fun alertId(timerId: Long) = 200_000 + (timerId % 100_000).toInt()
        fun outsourceId(timerId: Long) = 300_000 + (timerId % 100_000).toInt()
        fun infoId(seed: Long) = 400_000 + (seed % 100_000).toInt()
    }

    private val nm = NotificationManagerCompat.from(context)
    private val posted = ConcurrentHashMap.newKeySet<Int>()

    fun createChannels() {
        val sys = context.getSystemService(NotificationManager::class.java)
        sys.createNotificationChannels(
            listOf(
                NotificationChannel(CH_LIVE, context.getString(R.string.channel_live), NotificationManager.IMPORTANCE_LOW).apply {
                    description = context.getString(R.string.channel_live_desc)
                    setShowBadge(false)
                    setSound(null, null)
                    enableVibration(false)
                },
                NotificationChannel(CH_SERVICE, context.getString(R.string.channel_service), NotificationManager.IMPORTANCE_MIN).apply {
                    description = context.getString(R.string.channel_service_desc)
                    setShowBadge(false)
                },
                // Sound/vibration are played by AlertPlayer so each timer can pick its own tone.
                NotificationChannel(CH_ALERTS, context.getString(R.string.channel_alerts), NotificationManager.IMPORTANCE_HIGH).apply {
                    description = context.getString(R.string.channel_alerts_desc)
                    setSound(null, null)
                    enableVibration(false)
                },
                NotificationChannel(CH_OUTSOURCE, context.getString(R.string.channel_outsource), NotificationManager.IMPORTANCE_HIGH).apply {
                    description = context.getString(R.string.channel_outsource_desc)
                },
                NotificationChannel(CH_AUTOMATION, context.getString(R.string.channel_automation), NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = context.getString(R.string.channel_automation_desc)
                },
            )
        )
    }

    fun canPost(): Boolean =
        (Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
            nm.areNotificationsEnabled()

    @SuppressLint("MissingPermission")
    private fun post(id: Int, n: Notification) {
        if (!canPost()) return
        runCatching { nm.notify(id, n) }
        posted += id
    }

    fun cancel(id: Int) {
        nm.cancel(id)
        posted -= id
    }

    /** Ids that should exist right now for live timers. */
    fun desiredLiveIds(timers: List<TimerWithRequirements>): Set<Int> =
        timers.filter { wantsLive(it) }.map { liveId(it.id) }.toSet()

    fun wantsLive(t: TimerWithRequirements) = t.timer.notificationEnabled && t.timer.status.isLive

    /** Posts / updates / removes all live-timer notifications. */
    fun refresh(timers: List<TimerWithRequirements>, foregroundId: Int?) {
        val desired = desiredLiveIds(timers)
        timers.filter(::wantsLive).forEach { post(liveId(it.id), buildLive(it)) }
        // Include what the system still shows from an earlier process, not just this process's posts.
        val shown = posted + runCatching {
            context.getSystemService(NotificationManager::class.java).activeNotifications.map { it.id }
        }.getOrDefault(emptyList())
        val liveRange = 10_000 until 200_000
        shown.filter { it in liveRange && it !in desired && it != foregroundId }.forEach(::cancel)
        // Deleted timers: drop their stale alert / outsource nudges.
        val ids = timers.map { it.id }.toSet()
        shown.filter { it in 200_000 until 400_000 }
            .filter { pid -> ids.none { alertId(it) == pid || outsourceId(it) == pid } }
            .forEach(::cancel)
    }

    fun buildLive(t: TimerWithRequirements): Notification {
        val timer = t.timer
        val now = System.currentTimeMillis()
        val remaining = timer.remainingAt(now)
        val running = timer.status == TimerStatus.ACTIVE
        val base = SystemClock.elapsedRealtime() + remaining
        val statusLine = when (timer.status) {
            TimerStatus.ACTIVE -> "Ends ${TimeFmt.time(timer.endAtEpochMs ?: now)}" +
                (if (timer.outsourceable) " · outsourceable" else "")
            TimerStatus.PAUSED -> "Paused · ${TimeFmt.clock(remaining)} left"
            else -> timer.status.label
        }

        fun RemoteViews.bindCommon() {
            setTextViewText(R.id.n_title, timer.title)
            setTextViewText(R.id.n_status, statusLine)
            setChronometer(R.id.n_chrono, base, null, running)
            setChronometerCountDown(R.id.n_chrono, true)
        }

        val collapsed = RemoteViews(context.packageName, R.layout.notif_timer_collapsed).apply { bindCommon() }
        val expanded = RemoteViews(context.packageName, R.layout.notif_timer_expanded).apply {
            bindCommon()
            setTextViewText(R.id.n_reason, timer.reason.ifBlank { "${t.requirements.count { !it.done }} open requirement(s)" })
            setTextViewText(R.id.n_btn_toggle, if (running) "❚❚ Pause" else "▶ Resume")
            setOnClickPendingIntent(R.id.n_btn_source, PendingIntents.openSource(context, timer.id))
            setOnClickPendingIntent(R.id.n_btn_add, PendingIntents.action(context, TimerActionReceiver.ACTION_ADD, timer.id, 10))
            setOnClickPendingIntent(R.id.n_btn_toggle, PendingIntents.action(context, TimerActionReceiver.ACTION_TOGGLE, timer.id))
            setOnClickPendingIntent(R.id.n_btn_outsource, PendingIntents.outsource(context, timer.id))
            setOnClickPendingIntent(R.id.n_btn_done, PendingIntents.action(context, TimerActionReceiver.ACTION_COMPLETE, timer.id))
        }

        return NotificationCompat.Builder(context, CH_LIVE)
            .setSmallIcon(R.drawable.ic_stat_timer)
            .setContentTitle(timer.title)
            .setContentText(statusLine)
            .setSubText(if (running) TimeFmt.clock(remaining) else "Paused")
            .setStyle(NotificationCompat.DecoratedCustomViewStyle())
            .setCustomContentView(collapsed)
            .setCustomBigContentView(expanded)
            .setUsesChronometer(running)
            .setChronometerCountDown(true)
            .setWhen(if (running) (timer.endAtEpochMs ?: now) else now)
            .setShowWhen(running)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setColor(timer.urgencyColor ?: ContextCompat.getColor(context, R.color.brand))
            .setContentIntent(PendingIntents.openTimer(context, timer.id))
            .setGroup("live_timers")
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    fun buildServiceSummary(activeCount: Int): Notification =
        NotificationCompat.Builder(context, CH_SERVICE)
            .setSmallIcon(R.drawable.ic_stat_timer)
            .setContentTitle("TaskPulse is timing $activeCount task${if (activeCount == 1) "" else "s"}")
            .setContentText("Shade timer is off for these tasks. Tap to open.")
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setContentIntent(PendingIntents.openApp(context))
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()

    fun showCompletionAlert(t: TimerWithRequirements) {
        val timer = t.timer
        val n = NotificationCompat.Builder(context, CH_ALERTS)
            .setSmallIcon(R.drawable.ic_stat_timer)
            .setContentTitle("Time's up: ${timer.title}")
            .setContentText(
                if (timer.status == TimerStatus.EXPIRED) "Timer expired after ${TimeFmt.human(timer.durationMs)}."
                else "Marked ${timer.status.label.lowercase()}."
            )
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setAutoCancel(true)
            .setContentIntent(PendingIntents.openTimer(context, timer.id))
            .addAction(R.drawable.ic_add, "+5m", PendingIntents.action(context, TimerActionReceiver.ACTION_ADD, timer.id, 5))
            .addAction(R.drawable.ic_check, "Done", PendingIntents.action(context, TimerActionReceiver.ACTION_COMPLETE, timer.id))
            .addAction(R.drawable.ic_outsource, "Outsource", PendingIntents.outsource(context, timer.id))
            .build()
        post(alertId(timer.id), n)
    }

    fun showUrgencyAlert(t: TimerWithRequirements, minutes: Int) {
        val n = NotificationCompat.Builder(context, CH_ALERTS)
            .setSmallIcon(R.drawable.ic_stat_timer)
            .setContentTitle("$minutes min left: ${t.timer.title}")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setTimeoutAfter(60_000)
            .setContentIntent(PendingIntents.openTimer(context, t.id))
            .build()
        post(alertId(t.id), n)
    }

    /** Rule 4: high-priority nudge with one-tap Claude / Gemini hand-off actions. */
    fun showOutsourceAlert(t: TimerWithRequirements) {
        val timer = t.timer
        val remaining = TimeFmt.clock(timer.remainingAt(System.currentTimeMillis()))
        val preferred = timer.aiTarget
        val builder = NotificationCompat.Builder(context, CH_OUTSOURCE)
            .setSmallIcon(R.drawable.ic_outsource)
            .setContentTitle("Outsource \"${timer.title}\"?")
            .setContentText("$remaining left. Tap to send the prompt to ${if (preferred == AiTarget.EITHER) "Claude or Gemini" else preferred.label}.")
            .setStyle(
                NotificationCompat.BigTextStyle().bigText(
                    "$remaining left and this task is marked outsourceable. One tap copies a full prompt " +
                        "(task, reason, deadline, source, requirements) and opens the AI app."
                )
            )
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(PendingIntents.outsource(context, timer.id))
        if (preferred != AiTarget.GEMINI) {
            builder.addAction(R.drawable.ic_outsource, "Send to Claude", PendingIntents.outsource(context, timer.id, AiTarget.CLAUDE, autoSend = true))
        }
        if (preferred != AiTarget.CLAUDE) {
            builder.addAction(R.drawable.ic_outsource, "Send to Gemini", PendingIntents.outsource(context, timer.id, AiTarget.GEMINI, autoSend = true))
        }
        builder.addAction(R.drawable.ic_add, "+10m", PendingIntents.action(context, TimerActionReceiver.ACTION_ADD, timer.id, 10))
        post(outsourceId(timer.id), builder.build())
    }

    fun showInfo(title: String, text: String, timerId: Long?, link: String? = null) {
        val seed = System.currentTimeMillis()
        val content = when {
            link != null -> PendingIntents.openLink(context, link, (seed % 100_000).toInt())
            timerId != null -> PendingIntents.openTimer(context, timerId)
            else -> PendingIntents.openApp(context)
        }
        val n = NotificationCompat.Builder(context, CH_AUTOMATION)
            .setSmallIcon(R.drawable.ic_stat_timer)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(content)
            .build()
        post(infoId(seed), n)
    }

    fun cancelAlertsFor(timerId: Long) {
        cancel(alertId(timerId))
        cancel(outsourceId(timerId))
    }
}
