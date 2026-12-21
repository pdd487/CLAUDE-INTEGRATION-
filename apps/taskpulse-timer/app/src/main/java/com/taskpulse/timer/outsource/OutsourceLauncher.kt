package com.taskpulse.timer.outsource

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PersistableBundle
import android.content.ClipDescription
import com.taskpulse.timer.data.db.TimerWithRequirements
import com.taskpulse.timer.data.model.AiTarget
import com.taskpulse.timer.data.model.OutsourceMode
import com.taskpulse.timer.launch.Targets

enum class HandoffResult(val message: String) {
    OPENED_APP("Prompt copied — paste it into the chat"),
    SHARED_INTO_APP("Prompt sent to the app"),
    SHARE_SHEET("App not installed — pick where to send the prompt"),
    BROWSER("Opened in the browser — prompt is on your clipboard"),
    FAILED("Couldn't open anything — prompt is on your clipboard"),
}

object OutsourceLauncher {
    const val CLAUDE_PACKAGE = "com.anthropic.claude"
    const val GEMINI_PACKAGE = "com.google.android.apps.bard"
    private const val CLAUDE_WEB = "https://claude.ai/new"
    private const val GEMINI_WEB = "https://gemini.google.com/app"
    private const val MAX_URL_PROMPT = 6000

    fun packageFor(target: AiTarget): String = when (target) {
        AiTarget.GEMINI -> GEMINI_PACKAGE
        else -> CLAUDE_PACKAGE
    }

    fun isInstalled(context: Context, pkg: String): Boolean = try {
        context.packageManager.getPackageInfo(pkg, 0); true
    } catch (e: PackageManager.NameNotFoundException) {
        false
    }

    /** EITHER → whichever is installed, Claude first. */
    fun resolveTarget(context: Context, target: AiTarget): AiTarget = when (target) {
        AiTarget.EITHER -> when {
            isInstalled(context, CLAUDE_PACKAGE) -> AiTarget.CLAUDE
            isInstalled(context, GEMINI_PACKAGE) -> AiTarget.GEMINI
            else -> AiTarget.CLAUDE
        }
        else -> target
    }

    fun sourceLine(context: Context, t: TimerWithRequirements): String {
        val timer = t.timer
        if (!timer.hasSource) return ""
        val link = Targets.canonical(timer.sourceType, timer.sourceValue)
        val label = Targets.displayLabel(context, timer.sourceType, timer.sourceValue, timer.sourceLabel)
        return "${timer.sourceType.label}: $label — $link"
    }

    fun copy(context: Context, text: String, label: String = "TaskPulse outsource prompt") {
        val cm = context.getSystemService(ClipboardManager::class.java) ?: return
        val clip = ClipData.newPlainText(label, text)
        if (Build.VERSION.SDK_INT >= 33) {
            clip.description.extras = PersistableBundle().apply {
                putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, false)
            }
        }
        cm.setPrimaryClip(clip)
    }

    /** Copies the prompt, then opens (or shares into) the chosen AI app with fallbacks. */
    fun send(context: Context, prompt: String, target: AiTarget, mode: OutsourceMode): HandoffResult {
        copy(context, prompt)
        val resolved = resolveTarget(context, target)
        val pkg = packageFor(resolved)
        val pm = context.packageManager

        if (isInstalled(context, pkg)) {
            if (mode == OutsourceMode.SHARE_INTO_APP) {
                val share = Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_TEXT, prompt).setPackage(pkg)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (tryStart(context, share)) return HandoffResult.SHARED_INTO_APP
            }
            val launch = pm.getLaunchIntentForPackage(pkg)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (launch != null && tryStart(context, launch)) return HandoffResult.OPENED_APP
        }

        val chooser = Intent.createChooser(
            Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, prompt),
            "Send prompt to ${resolved.label}…"
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (tryStart(context, chooser)) return HandoffResult.SHARE_SHEET
        return if (openInBrowser(context, prompt, resolved)) HandoffResult.BROWSER else HandoffResult.FAILED
    }

    fun openInBrowser(context: Context, prompt: String, target: AiTarget): Boolean {
        copy(context, prompt)
        val url = when (resolveTarget(context, target)) {
            AiTarget.GEMINI -> GEMINI_WEB
            else -> if (prompt.length <= MAX_URL_PROMPT) "$CLAUDE_WEB?q=${Uri.encode(prompt)}" else CLAUDE_WEB
        }
        return tryStart(context, Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun shareSheet(context: Context, prompt: String): Boolean = tryStart(
        context,
        Intent.createChooser(
            Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, prompt),
            "Share outsource prompt"
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    )

    private fun tryStart(context: Context, intent: Intent): Boolean = try {
        context.startActivity(intent); true
    } catch (e: ActivityNotFoundException) {
        false
    } catch (e: SecurityException) {
        false
    }
}
