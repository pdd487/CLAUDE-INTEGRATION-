package com.taskpulse.timer.util

import android.content.BroadcastReceiver
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Runs suspending work from a BroadcastReceiver while keeping the broadcast alive (goAsync),
 * finishing within the ~10 s receiver budget.
 */
fun BroadcastReceiver.runAsync(tag: String, block: suspend CoroutineScope.() -> Unit) {
    val pending = goAsync()
    CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
        try {
            withTimeoutOrNull(9_000) { block() } ?: Log.w(tag, "Receiver work timed out")
        } catch (t: Throwable) {
            Log.e(tag, "Receiver work failed", t)
        } finally {
            pending.finish()
        }
    }
}
