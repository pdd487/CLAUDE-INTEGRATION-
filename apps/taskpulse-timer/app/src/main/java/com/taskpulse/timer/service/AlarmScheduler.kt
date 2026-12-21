package com.taskpulse.timer.service

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.util.Log
import com.taskpulse.timer.data.db.TimerWithRequirements
import com.taskpulse.timer.data.model.TimerStatus

/**
 * Wakes the app for each running timer's end and its next unfired threshold, so expiry and
 * "time remaining" rules fire on time even if the service was killed or the device dozes.
 *
 *  - End of timer: setAlarmClock (exempt from Doze throttling; shows the alarm icon).
 *  - Next threshold: setExactAndAllowWhileIdle.
 *  - Without exact-alarm access: inexact allow-while-idle alarms (the running service still ticks).
 */
class AlarmScheduler(private val context: Context) {
    private val am = context.getSystemService(AlarmManager::class.java)

    fun canScheduleExact(): Boolean = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()

    fun rescheduleAll(timers: List<TimerWithRequirements>, thresholdsMinutes: Collection<Int>) {
        val now = System.currentTimeMillis()
        for (t in timers) {
            val timer = t.timer
            val end = timer.endAtEpochMs
            if (timer.status != TimerStatus.ACTIVE || end == null) {
                cancel(timer.id)
                continue
            }
            scheduleEnd(timer.id, end)
            val fired = timer.firedSet()
            val nextThreshold = thresholdsMinutes
                .filter { it > 0 && it !in fired }
                .map { end - it * 60_000L }
                .filter { it > now }
                .minOrNull()
            if (nextThreshold != null) scheduleCheckpoint(timer.id, nextThreshold) else cancelCheckpoint(timer.id)
        }
    }

    private fun scheduleEnd(timerId: Long, at: Long) {
        val pi = pending(timerId, KIND_END)
        try {
            if (canScheduleExact()) {
                am.setAlarmClock(AlarmManager.AlarmClockInfo(at, PendingIntents.openTimer(context, timerId)), pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            }
        } catch (e: SecurityException) {
            Log.w(TAG, "Exact alarm denied, falling back", e)
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        }
    }

    private fun scheduleCheckpoint(timerId: Long, at: Long) {
        val pi = pending(timerId, KIND_CHECKPOINT)
        try {
            if (canScheduleExact()) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        } catch (e: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        }
    }

    fun cancel(timerId: Long) {
        am.cancel(pending(timerId, KIND_END))
        cancelCheckpoint(timerId)
    }

    private fun cancelCheckpoint(timerId: Long) = am.cancel(pending(timerId, KIND_CHECKPOINT))

    private fun pending(timerId: Long, kind: String): PendingIntent =
        PendingIntent.getBroadcast(
            context, 0,
            Intent(context, TimerAlarmReceiver::class.java)
                .setAction(TimerAlarmReceiver.ACTION_ALARM)
                .setData(Uri.parse("taskpulse://alarm/$kind/$timerId"))
                .putExtra(TimerActionReceiver.EXTRA_TIMER_ID, timerId),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    private companion object {
        const val TAG = "AlarmScheduler"
        const val KIND_END = "end"
        const val KIND_CHECKPOINT = "checkpoint"
    }
}
