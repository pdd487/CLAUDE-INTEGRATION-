package com.taskpulse.timer.overlay

import android.content.Context
import android.provider.Settings
import android.view.WindowManager
import com.taskpulse.timer.AppGraph
import com.taskpulse.timer.data.db.TimerWithRequirements
import com.taskpulse.timer.data.prefs.AppSettings
import kotlinx.coroutines.launch

/**
 * Owns the floating bubbles (one per timer with "bubble" on). Lives inside [TimerService] and is
 * driven by its Room snapshot. Must be called on the main thread.
 */
class OverlayController(private val context: Context, private val graph: AppGraph) {

    private val wm = context.getSystemService(WindowManager::class.java)
    private val bubbles = LinkedHashMap<Long, BubbleView>()
    private val dismissZone by lazy { DismissZone(context, wm) }

    fun update(timers: List<TimerWithRequirements>, settings: AppSettings) {
        if (!Settings.canDrawOverlays(context)) {
            removeAll()
            return
        }
        val wanted = timers.filter { it.timer.bubbleEnabled && it.timer.status.isLive }
        val wantedIds = wanted.map { it.id }.toSet()
        bubbles.keys.filter { it !in wantedIds }.forEach { id -> bubbles.remove(id)?.detach() }
        wanted.forEachIndexed { index, t ->
            val bubble = bubbles.getOrPut(t.id) {
                BubbleView(context, wm, dismissZone, t.id, index, callbacks).also { it.attach() }
            }
            bubble.bind(t, settings)
        }
    }

    fun removeAll() {
        bubbles.values.forEach { it.detach() }
        bubbles.clear()
        dismissZone.hide()
    }

    private val callbacks = object : BubbleView.Callbacks {
        override fun onToggle(timerId: Long) { graph.appScope.launch { graph.controller.toggle(timerId) } }
        override fun onAdd(timerId: Long, minutes: Int) { graph.appScope.launch { graph.controller.addTime(timerId, minutes) } }
        /** Dismiss hides the bubble only; the timer and its shade notification keep running. */
        override fun onDismiss(timerId: Long) {
            bubbles.remove(timerId)?.detach()
            graph.appScope.launch {
                graph.repo.log("bubble", "Bubble dismissed (timer keeps running)", timerId)
                graph.controller.setBubbleEnabled(timerId, false)
            }
        }
    }
}
