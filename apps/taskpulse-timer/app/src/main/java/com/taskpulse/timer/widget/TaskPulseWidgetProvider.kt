package com.taskpulse.timer.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.os.Bundle
import com.taskpulse.timer.graph
import com.taskpulse.timer.util.runAsync

/**
 * Why RemoteViews instead of Glance: the countdown digits use the platform Chronometer in
 * countdown mode, which ticks every second inside the launcher with no app wakeups. Glance has no
 * Chronometer, so it would need a redraw every second (battery-hostile and throttled). RemoteViews
 * also gives exact per-size layouts via Map<SizeF, RemoteViews> on Android 12+.
 */
class TaskPulseWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val graph = context.graph
        runAsync("WidgetProvider") {
            val timers = graph.repo.getAll()
            appWidgetIds.forEach { graph.widgets.update(it, timers) }
        }
    }

    override fun onAppWidgetOptionsChanged(context: Context, appWidgetManager: AppWidgetManager, appWidgetId: Int, newOptions: Bundle) {
        val graph = context.graph
        runAsync("WidgetProvider") { graph.widgets.update(appWidgetId, graph.repo.getAll()) }
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        val graph = context.graph
        runAsync("WidgetProvider") { appWidgetIds.forEach { graph.widgets.delete(it) } }
    }
}
