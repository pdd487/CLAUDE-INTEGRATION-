package com.taskpulse.timer.feedback

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import com.taskpulse.timer.BuildConfig
import com.taskpulse.timer.data.db.AppDatabase
import com.taskpulse.timer.data.db.FeedbackDao
import com.taskpulse.timer.data.db.FeedbackEntity
import com.taskpulse.timer.notes.NoteSyncManager
import com.taskpulse.timer.util.TimeFmt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File

object FeedbackCategories {
    val all = listOf("Widget", "Notification", "Bubble", "Outsource", "Notes", "Automation", "UI/UX", "Bug")
    const val GENERAL = "General"
}

/** Device/app facts printed at the top of update_request.txt. */
data class BuildInfo(
    val appName: String,
    val versionName: String,
    val versionCode: Int,
    val packageName: String,
    val apiLevel: Int,
    val androidRelease: String,
    val device: String,
    val dbVersion: Int,
)

object UpdateRequestFormatter {
    const val INSTRUCTION =
        "Apply the following requested updates to TaskPulse Timer. Preserve existing Room schema " +
            "migrations and If/Then rule compatibility. Output only modified/new files with full code."

    fun format(items: List<FeedbackEntity>, info: BuildInfo, now: Long): String = buildString {
        appendLine("=== ${info.appName} — Update Request ===")
        appendLine()
        appendLine(INSTRUCTION)
        appendLine()
        appendLine("App: ${info.appName}")
        appendLine("Version: ${info.versionName} (versionCode ${info.versionCode})")
        appendLine("Package: ${info.packageName}")
        appendLine("Android: ${info.androidRelease} (API ${info.apiLevel})")
        appendLine("Device: ${info.device}")
        appendLine("Room schema version: ${info.dbVersion}")
        appendLine("Stack: Kotlin, Jetpack Compose (Material 3), RemoteViews widget, Room, DataStore, WorkManager")
        appendLine("Generated: ${TimeFmt.iso(now)}")
        appendLine("Open items: ${items.size}")
        appendLine()
        if (items.isEmpty()) {
            appendLine("(No open requests.)")
        }
        val order = FeedbackCategories.all + FeedbackCategories.GENERAL
        val grouped = items.groupBy { if (it.category in order) it.category else FeedbackCategories.GENERAL }
        var n = 1
        for (cat in order) {
            val list = grouped[cat] ?: continue
            appendLine("--- $cat (${list.size}) ---")
            for (item in list.sortedBy { it.at }) {
                val lines = item.text.trim().lines()
                appendLine("$n. [${TimeFmt.stamp(item.at)}] ${lines.first()}")
                lines.drop(1).forEach { appendLine("   $it") }
                n++
            }
            appendLine()
        }
        appendLine("=== End of update request ===")
    }
}

/**
 * Suggestions / bug notes. Each change rewrites `update_request.txt` in full — internal storage
 * always, and the chosen notes folder when one is set — so the file is always a ready-to-paste
 * prompt for Claude or Gemini. Archived items move to `update_request_archive.txt`.
 */
class FeedbackRepository(
    private val context: Context,
    private val dao: FeedbackDao,
    private val notes: NoteSyncManager,
) {
    companion object {
        const val FILE_NAME = "update_request.txt"
        const val ARCHIVE_NAME = "update_request_archive.txt"
    }

    private val dir: File get() = File(context.filesDir, "feedback").apply { mkdirs() }
    val internalFile: File get() = File(dir, FILE_NAME)
    private val archiveFile: File get() = File(dir, ARCHIVE_NAME)

    fun observeAll(): Flow<List<FeedbackEntity>> = dao.observeAll()

    fun buildInfo(): BuildInfo = BuildInfo(
        appName = "TaskPulse Timer",
        versionName = BuildConfig.VERSION_NAME,
        versionCode = BuildConfig.VERSION_CODE,
        packageName = context.packageName,
        apiLevel = Build.VERSION.SDK_INT,
        androidRelease = Build.VERSION.RELEASE,
        device = "${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL}",
        dbVersion = AppDatabase.VERSION,
    )

    suspend fun add(category: String, text: String): Uri? {
        if (text.isBlank()) return null
        dao.insert(FeedbackEntity(category = category, text = text.trim()))
        return regenerate()
    }

    suspend fun delete(id: Long): Uri? {
        dao.delete(id)
        return regenerate()
    }

    suspend fun prompt(): String =
        UpdateRequestFormatter.format(dao.getActive(), buildInfo(), System.currentTimeMillis())

    /** Marks everything sent, appends it to the archive file, and resets the request file. */
    suspend fun archiveSent(): Int = withContext(Dispatchers.IO) {
        val active = dao.getActive()
        if (active.isEmpty()) return@withContext 0
        val now = System.currentTimeMillis()
        val block = buildString {
            appendLine("##### Archived ${TimeFmt.readable(now)} (${active.size} items)")
            append(UpdateRequestFormatter.format(active, buildInfo(), now))
            appendLine()
        }
        archiveFile.appendText(block)
        notes.writeFolderFile(ARCHIVE_NAME, archiveFile.readText())
        dao.archiveAll(now)
        regenerate()
        active.size
    }

    suspend fun clearArchived() {
        dao.deleteArchived()
    }

    /** Rewrites update_request.txt everywhere. Returns the SAF copy's Uri if one was written. */
    suspend fun regenerate(): Uri? = withContext(Dispatchers.IO) {
        val text = prompt()
        internalFile.writeText(text)
        notes.writeFolderFile(FILE_NAME, text)
    }

    fun shareIntent(): Intent {
        if (!internalFile.exists()) internalFile.writeText("")
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", internalFile)
        val send = Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_SUBJECT, "TaskPulse Timer update request")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return Intent.createChooser(send, "Share $FILE_NAME")
    }
}
