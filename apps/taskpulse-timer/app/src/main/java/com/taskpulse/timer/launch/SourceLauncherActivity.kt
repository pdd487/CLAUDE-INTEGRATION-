package com.taskpulse.timer.launch

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.lifecycle.lifecycleScope
import androidx.activity.ComponentActivity
import com.taskpulse.timer.graph
import com.taskpulse.timer.ui.MainActivity
import kotlinx.coroutines.launch

/**
 * Invisible trampoline *activity* (Android 12+ forbids launching activities from notification
 * broadcast trampolines). Resolves a timer's source or a requirement's link and opens it.
 */
class SourceLauncherActivity : ComponentActivity() {

    companion object {
        const val EXTRA_TIMER_ID = "timer_id"
        const val EXTRA_REQUIREMENT_ID = "requirement_id"
        const val EXTRA_LINK = "link"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val timerId = intent.getLongExtra(EXTRA_TIMER_ID, 0)
        val requirementId = intent.getLongExtra(EXTRA_REQUIREMENT_ID, 0)
        val rawLink = intent.getStringExtra(EXTRA_LINK)

        lifecycleScope.launch {
            val repo = graph.repo
            val (link, label) = when {
                !rawLink.isNullOrBlank() -> rawLink to rawLink
                requirementId > 0 -> repo.getRequirement(requirementId)?.let { it.link to it.label } ?: ("" to "")
                timerId > 0 -> repo.getTimer(timerId)?.let {
                    Targets.canonical(it.sourceType, it.sourceValue) to it.title
                } ?: ("" to "")
                else -> "" to ""
            }
            val opened = link.isNotBlank() && Targets.launch(this@SourceLauncherActivity, Targets.intentForLink(this@SourceLauncherActivity, link))
            if (opened) {
                repo.log("source", "Opened ${if (requirementId > 0) "requirement \"$label\"" else "source"}: $link", timerId.takeIf { it > 0 })
            } else {
                Toast.makeText(
                    this@SourceLauncherActivity,
                    if (link.isBlank()) "No source attached — opening the timer" else "Nothing installed can open $link",
                    Toast.LENGTH_SHORT
                ).show()
                if (timerId > 0) {
                    startActivity(
                        Intent(this@SourceLauncherActivity, MainActivity::class.java)
                            .putExtra(MainActivity.EXTRA_OPEN_TIMER, timerId)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    )
                }
            }
            setResult(Activity.RESULT_OK)
            finish()
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
        }
    }
}
