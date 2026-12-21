package com.taskpulse.timer.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.taskpulse.timer.graph
import com.taskpulse.timer.util.runAsync

/** Handles taps from widgets, notifications and the bubble. */
class TimerActionReceiver : BroadcastReceiver() {
    companion object {
        const val EXTRA_TIMER_ID = "timer_id"
        const val EXTRA_VALUE = "value"

        const val ACTION_TOGGLE = "com.taskpulse.timer.action.TOGGLE"
        const val ACTION_ADD = "com.taskpulse.timer.action.ADD"
        const val ACTION_COMPLETE = "com.taskpulse.timer.action.COMPLETE"
        const val ACTION_RESET = "com.taskpulse.timer.action.RESET"
        const val ACTION_TOGGLE_REQUIREMENT = "com.taskpulse.timer.action.TOGGLE_REQ"
        const val ACTION_TOGGLE_NOTIFICATION = "com.taskpulse.timer.action.TOGGLE_NOTIF"
        const val ACTION_TOGGLE_BUBBLE = "com.taskpulse.timer.action.TOGGLE_BUBBLE"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getLongExtra(EXTRA_TIMER_ID, 0)
        val value = intent.getLongExtra(EXTRA_VALUE, 0)
        val controller = context.graph.controller
        runAsync("TimerActionReceiver") {
            when (intent.action) {
                ACTION_TOGGLE -> controller.toggle(id)
                ACTION_ADD -> controller.addTime(id, value.toInt().coerceAtLeast(1))
                ACTION_COMPLETE -> controller.complete(id)
                ACTION_RESET -> controller.reset(id)
                ACTION_TOGGLE_REQUIREMENT -> controller.toggleRequirement(value)
                ACTION_TOGGLE_NOTIFICATION -> controller.toggleNotification(id)
                ACTION_TOGGLE_BUBBLE -> controller.toggleBubble(id)
            }
        }
    }
}

/** Fires at a timer's end and at its next threshold checkpoint. */
class TimerAlarmReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION_ALARM = "com.taskpulse.timer.action.ALARM"
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_ALARM) return
        runAsync("TimerAlarmReceiver") { context.graph.controller.onAlarm() }
    }
}

/** Restores running timers after reboot, app update, or clock change. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED -> runAsync("BootReceiver") { context.graph.controller.onAlarm() }
        }
    }
}
