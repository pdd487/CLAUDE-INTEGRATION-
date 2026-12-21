package com.taskpulse.timer

import android.app.Application
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.taskpulse.timer.domain.automation.DefaultRules
import com.taskpulse.timer.notes.NoteSyncWorker
import com.taskpulse.timer.service.SystemEventMonitor
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

class TaskPulseApp : Application() {
    lateinit var graph: AppGraph
        private set

    override fun onCreate() {
        super.onCreate()
        graph = AppGraph(this)
        graph.notifications.createChannels()

        graph.appScope.launch {
            val s = graph.settings.current()
            if (!s.defaultRulesSeeded) {
                graph.rules.seed(DefaultRules.all)
                graph.settings.update { it.copy(defaultRulesSeeded = true) }
            }
            graph.controller.refreshEverything()
        }

        SystemEventMonitor(this) { event ->
            graph.appScope.launch { graph.engine.dispatch(event) }
        }.register()

        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                graph.appScope.launch { graph.controller.onAppForeground() }
            }
        })

        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            NoteSyncWorker.NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<NoteSyncWorker>(15, TimeUnit.MINUTES).build()
        )
    }
}
