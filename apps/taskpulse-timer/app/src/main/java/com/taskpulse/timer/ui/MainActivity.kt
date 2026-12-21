package com.taskpulse.timer.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.taskpulse.timer.graph
import com.taskpulse.timer.ui.theme.TaskPulseTheme

class MainActivity : ComponentActivity() {

    companion object {
        const val EXTRA_OPEN_TIMER = "open_timer_id"
        const val EXTRA_NEW_TIMER = "new_timer"
    }

    /** One-shot navigation request from an intent (widget / notification tap). */
    private val pendingNav = mutableStateOf<NavRequest?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIntent(intent)
        setContent {
            val settings by graph.settings.flow.collectAsStateWithLifecycle(initialValue = null)
            val s = settings ?: return@setContent
            TaskPulseTheme(mode = s.themeMode, dynamic = s.dynamicColor) {
                TaskPulseNavHost(
                    startOnboarding = !s.onboardingDone,
                    navRequest = pendingNav.value,
                    onNavHandled = { pendingNav.value = null },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        intent ?: return
        val timerId = intent.getLongExtra(EXTRA_OPEN_TIMER, 0)
        pendingNav.value = when {
            timerId > 0 -> NavRequest.Timer(timerId)
            intent.getBooleanExtra(EXTRA_NEW_TIMER, false) -> NavRequest.NewTimer
            else -> pendingNav.value
        }
    }
}

sealed interface NavRequest {
    data class Timer(val id: Long) : NavRequest
    data object NewTimer : NavRequest
}
