package com.taskpulse.timer.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.util.Log
import com.taskpulse.timer.data.db.TimerWithRequirements
import com.taskpulse.timer.data.db.WidgetConfigDao
import com.taskpulse.timer.data.db.WidgetConfigEntity
import com.taskpulse.timer.data.model.TimerStatus

/** Pushes fresh RemoteViews to every placed TaskPulse widget. */
class WidgetUpdater(private val context: Context, private val dao: WidgetConfigDao) {

    private val manager get() = AppWidgetManager.getInstance(context)
    private val renderer by lazy { WidgetRenderer(context) }

    fun widgetIds(): IntArray =
        manager.getAppWidgetIds(ComponentName(context, TaskPulseWidgetProvider::class.java))

    suspend fun updateAll(timers: List<TimerWithRequirements>) {
        for (id in widgetIds()) update(id, timers)
    }

    suspend fun update(appWidgetId: Int, timers: List<TimerWithRequirements>) {
        val cfg = dao.get(appWidgetId) ?: WidgetConfigEntity(appWidgetId)
        val timer = pick(cfg, timers)
        try {
            val views = renderer.render(manager.getAppWidgetOptions(appWidgetId), cfg, timer)
            manager.updateAppWidget(appWidgetId, views)
        } catch (e: Exception) {
            Log.e("WidgetUpdater", "Widget $appWidgetId update failed", e)
        }
    }

    suspend fun configFor(appWidgetId: Int): WidgetConfigEntity = dao.get(appWidgetId) ?: WidgetConfigEntity(appWidgetId)
    suspend fun save(cfg: WidgetConfigEntity) = dao.upsert(cfg)
    suspend fun delete(appWidgetId: Int) = dao.delete(appWidgetId)

    companion object {
        /** A pinned timer if it still exists, else the most urgent live timer, else the newest ready one. */
        fun pick(cfg: WidgetConfigEntity, timers: List<TimerWithRequirements>): TimerWithRequirements? {
            cfg.timerId?.let { id -> timers.firstOrNull { it.id == id }?.let { return it } }
            return timers.filter { it.timer.status == TimerStatus.ACTIVE }.minByOrNull { it.timer.endAtEpochMs ?: Long.MAX_VALUE }
                ?: timers.firstOrNull { it.timer.status == TimerStatus.PAUSED }
                ?: timers.filter { it.timer.status == TimerStatus.READY }.maxByOrNull { it.timer.createdAt }
        }
    }
}
