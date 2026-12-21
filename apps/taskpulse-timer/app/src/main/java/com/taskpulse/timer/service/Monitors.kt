package com.taskpulse.timer.service

import android.app.AppOpsManager
import android.app.NotificationManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Process
import androidx.core.content.ContextCompat
import com.taskpulse.timer.data.db.TimerWithRequirements
import com.taskpulse.timer.data.model.TimerStatus
import com.taskpulse.timer.domain.automation.AutomationEvent
import com.taskpulse.timer.domain.automation.TriggerType
import com.taskpulse.timer.launch.Targets

/**
 * Detects which app is in front using Usage Access, and emits SOURCE_APP_OPENED / _CLOSED for
 * running timers whose source resolves to that app. Polled every 2 s by [TimerService].
 */
class ForegroundAppMonitor(private val context: Context) {
    private val usm = context.getSystemService(UsageStatsManager::class.java)
    private var lastQuery = System.currentTimeMillis() - 10_000
    private var currentPackage: String? = null
    private val packageCache = HashMap<Long, Pair<String, String?>>() // timerId → (sourceKey, package)

    fun hasAccess(): Boolean = hasUsageAccess(context)

    fun poll(timers: List<TimerWithRequirements>): List<AutomationEvent> {
        if (!hasAccess()) return emptyList()
        val now = System.currentTimeMillis()
        val events = usm.queryEvents(lastQuery - 1_000, now)
        lastQuery = now
        var latest: String? = null
        val e = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            @Suppress("DEPRECATION")
            val resumed = if (Build.VERSION.SDK_INT >= 29) e.eventType == UsageEvents.Event.ACTIVITY_RESUMED
            else e.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND
            if (resumed) latest = e.packageName
        }
        val previous = currentPackage
        if (latest == null || latest == previous) return emptyList()
        currentPackage = latest

        val out = ArrayList<AutomationEvent>()
        for (t in timers) {
            if (t.timer.status != TimerStatus.ACTIVE || !t.timer.hasSource) continue
            val pkg = sourcePackage(t) ?: continue
            if (latest == pkg && previous != pkg) out += AutomationEvent(TriggerType.SOURCE_APP_OPENED, t.id)
            if (previous == pkg && latest != pkg) out += AutomationEvent(TriggerType.SOURCE_APP_CLOSED, t.id)
        }
        return out
    }

    private fun sourcePackage(t: TimerWithRequirements): String? {
        val key = "${t.timer.sourceType}|${t.timer.sourceValue}"
        packageCache[t.id]?.let { (k, pkg) -> if (k == key) return pkg }
        val pkg = Targets.resolvePackage(context, t.timer.sourceType, t.timer.sourceValue)
        packageCache[t.id] = key to pkg
        return pkg
    }

    companion object {
        fun hasUsageAccess(context: Context): Boolean {
            val ops = context.getSystemService(AppOpsManager::class.java) ?: return false
            val mode = if (Build.VERSION.SDK_INT >= 29) {
                ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
            } else {
                @Suppress("DEPRECATION")
                ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
            }
            return mode == AppOpsManager.MODE_ALLOWED
        }
    }
}

/**
 * Screen-unlock and Do Not Disturb broadcasts can only be received by runtime-registered
 * receivers, so this lives for the process lifetime (kept alive by the service while timers run).
 */
class SystemEventMonitor(
    private val context: Context,
    private val onEvent: (AutomationEvent) -> Unit,
) {
    private var registered = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_USER_PRESENT -> onEvent(AutomationEvent(TriggerType.SCREEN_UNLOCKED))
                NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED ->
                    onEvent(AutomationEvent(TriggerType.DND_CHANGED, flag = isDndOn(ctx)))
            }
        }
    }

    fun register() {
        if (registered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED)
        }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        registered = true
    }

    companion object {
        fun isDndOn(context: Context): Boolean {
            val nm = context.getSystemService(NotificationManager::class.java) ?: return false
            return nm.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL &&
                nm.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_UNKNOWN
        }
    }
}
