package com.taskpulse.timer.service

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.taskpulse.timer.data.model.AiTarget
import com.taskpulse.timer.launch.SourceLauncherActivity
import com.taskpulse.timer.outsource.OutsourceActivity
import com.taskpulse.timer.ui.MainActivity

/**
 * Every PendingIntent used by the widget, notifications and bubble. Each carries a unique data URI
 * so the system never merges two of them, and all are immutable (required on Android 12+).
 */
object PendingIntents {
    private const val FLAGS = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

    private fun uri(vararg parts: Any): Uri = Uri.parse("taskpulse://" + parts.joinToString("/"))

    fun actionIntent(context: Context, action: String, timerId: Long, extra: Long = 0): Intent =
        Intent(context, TimerActionReceiver::class.java)
            .setAction(action)
            .setData(uri("action", action, timerId, extra))
            .putExtra(TimerActionReceiver.EXTRA_TIMER_ID, timerId)
            .putExtra(TimerActionReceiver.EXTRA_VALUE, extra)

    fun action(context: Context, action: String, timerId: Long, extra: Long = 0): PendingIntent =
        PendingIntent.getBroadcast(context, 0, actionIntent(context, action, timerId, extra), FLAGS)

    fun sourceIntent(context: Context, timerId: Long, requirementId: Long = 0): Intent =
        Intent(context, SourceLauncherActivity::class.java)
            .setData(uri("source", timerId, requirementId))
            .putExtra(SourceLauncherActivity.EXTRA_TIMER_ID, timerId)
            .putExtra(SourceLauncherActivity.EXTRA_REQUIREMENT_ID, requirementId)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun openSource(context: Context, timerId: Long, requirementId: Long = 0): PendingIntent =
        PendingIntent.getActivity(context, 0, sourceIntent(context, timerId, requirementId), FLAGS)

    fun outsourceIntent(context: Context, timerId: Long, target: AiTarget? = null, autoSend: Boolean = false): Intent =
        Intent(context, OutsourceActivity::class.java)
            .setData(uri("outsource", timerId, target?.name ?: "ask", autoSend))
            .putExtra(OutsourceActivity.EXTRA_TIMER_ID, timerId)
            .putExtra(OutsourceActivity.EXTRA_TARGET, target?.name)
            .putExtra(OutsourceActivity.EXTRA_AUTO_SEND, autoSend)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun outsource(context: Context, timerId: Long, target: AiTarget? = null, autoSend: Boolean = false): PendingIntent =
        PendingIntent.getActivity(context, 0, outsourceIntent(context, timerId, target, autoSend), FLAGS)

    fun openTimer(context: Context, timerId: Long): PendingIntent =
        PendingIntent.getActivity(
            context, 0,
            Intent(context, MainActivity::class.java)
                .setData(uri("timer", timerId))
                .putExtra(MainActivity.EXTRA_OPEN_TIMER, timerId)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            FLAGS
        )

    fun newTimer(context: Context): PendingIntent =
        PendingIntent.getActivity(
            context, 0,
            Intent(context, MainActivity::class.java)
                .setData(uri("new"))
                .putExtra(MainActivity.EXTRA_NEW_TIMER, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            FLAGS
        )

    fun openApp(context: Context): PendingIntent =
        PendingIntent.getActivity(
            context, 0,
            Intent(context, MainActivity::class.java).setData(uri("home"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            FLAGS
        )

    /** Opens an arbitrary link (automation fallback notification). */
    fun openLink(context: Context, link: String, code: Int): PendingIntent =
        PendingIntent.getActivity(
            context, code,
            Intent(context, SourceLauncherActivity::class.java)
                .setData(uri("link", code))
                .putExtra(SourceLauncherActivity.EXTRA_LINK, link)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            FLAGS
        )
}
