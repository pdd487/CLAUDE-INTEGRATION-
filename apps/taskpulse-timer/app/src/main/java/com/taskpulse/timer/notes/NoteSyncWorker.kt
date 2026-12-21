package com.taskpulse.timer.notes

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.taskpulse.timer.graph

/** Periodic (15 min) re-check of linked notes for edits made in Obsidian, Markor, Syncthing, … */
class NoteSyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val graph = applicationContext.graph
        if (graph.settings.current().notesFolderUri == null) return Result.success()
        return runCatching { graph.controller.pollNotes(liveOnly = false) }
            .fold({ Result.success() }, { Result.retry() })
    }

    companion object {
        const val NAME = "taskpulse-note-sync"
    }
}
