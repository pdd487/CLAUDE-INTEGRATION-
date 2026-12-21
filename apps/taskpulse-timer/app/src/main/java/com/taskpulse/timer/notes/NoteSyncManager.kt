package com.taskpulse.timer.notes

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.documentfile.provider.DocumentFile
import com.taskpulse.timer.data.db.TimerWithRequirements
import com.taskpulse.timer.data.prefs.SettingsRepository
import com.taskpulse.timer.data.repo.TimerRepository
import com.taskpulse.timer.launch.Targets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

sealed interface NoteResult {
    data class Written(val uri: Uri, val external: ExternalChange?) : NoteResult
    data class Pulled(val external: ExternalChange) : NoteResult
    data object Unchanged : NoteResult
    data object NoFolder : NoteResult
    data object NoNote : NoteResult
    data class Failed(val message: String) : NoteResult
}

/**
 * Two-way sync between timers and Markdown notes in a Storage Access Framework folder.
 *
 * SAF documents can't be watched with FileObserver, so "observation" is a cheap content check:
 * on app open, on timer start/resume, every 30 s while the timer service runs, and every 15 min
 * via WorkManager. TaskPulse stores the exact text it last wrote; any difference on disk is an
 * external edit and is three-way merged (see [NoteMerge]) before TaskPulse writes again.
 */
class NoteSyncManager(
    private val context: Context,
    private val repo: TimerRepository,
    private val settings: SettingsRepository,
) {
    private val mutex = Mutex()
    private val resolver get() = context.contentResolver

    suspend fun folder(): DocumentFile? {
        val uri = settings.current().notesFolderUri ?: return null
        return runCatching { DocumentFile.fromTreeUri(context, Uri.parse(uri)) }
            .getOrNull()
            ?.takeIf { it.canWrite() }
    }

    /**
     * Writes the timer's note. Pulls any external edit first so it is never overwritten.
     * @param create create the file when the timer has none yet (or it was deleted).
     */
    suspend fun write(timerId: Long, create: Boolean): NoteResult = mutex.withLock {
        withContext(Dispatchers.IO) { writeLocked(timerId, create) }
    }

    /** Checks the note on disk and merges external edits into the timer. */
    suspend fun pull(timerId: Long): NoteResult = mutex.withLock {
        withContext(Dispatchers.IO) {
            val t = repo.get(timerId) ?: return@withContext NoteResult.NoNote
            val uri = t.timer.noteUri?.let(Uri::parse) ?: return@withContext NoteResult.NoNote
            val content = read(uri) ?: return@withContext NoteResult.NoNote
            if (content == t.timer.noteLastWritten) return@withContext NoteResult.Unchanged
            val change = applyExternal(t, content)
            // Normalize the file so frontmatter and checklist agree again.
            val fresh = repo.get(timerId) ?: return@withContext NoteResult.Pulled(change)
            writeContent(fresh, uri)
            NoteResult.Pulled(change)
        }
    }

    private suspend fun writeLocked(timerId: Long, create: Boolean): NoteResult {
        val folder = folder() ?: return NoteResult.NoFolder
        var t = repo.get(timerId) ?: return NoteResult.Failed("Timer $timerId not found")
        val fileName = NoteMarkdown.fileName(t.timer.id, t.timer.title)

        var uri: Uri? = t.timer.noteUri?.let(Uri::parse)?.takeIf { exists(it) }
        if (uri == null) {
            uri = folder.findFile(fileName)?.uri
            if (uri == null) {
                if (!create) return NoteResult.NoNote
                // octet-stream keeps the ".md" name exactly as given on every provider.
                uri = folder.createFile("application/octet-stream", fileName)?.uri
                    ?: return NoteResult.Failed("Could not create $fileName")
            }
        }

        var external: ExternalChange? = null
        val onDisk = read(uri)
        if (!onDisk.isNullOrEmpty() && onDisk != t.timer.noteLastWritten) {
            external = applyExternal(t, onDisk)
            t = repo.get(timerId) ?: return NoteResult.Failed("Timer vanished")
        }
        return if (writeContent(t, uri)) NoteResult.Written(uri, external?.takeIf { it.anyChange })
        else NoteResult.Failed("Write failed for $fileName")
    }

    private suspend fun applyExternal(t: TimerWithRequirements, content: String): ExternalChange {
        val base = t.timer.noteLastWritten?.let { runCatching { NoteMarkdown.parse(it) }.getOrNull() }
        val current = NoteMarkdown.parse(content)
        val change = NoteMerge.merge(t, base, current)
        if (change.anyChange) {
            repo.mutate(t.id) {
                it.copy(
                    title = change.title,
                    reason = change.reason,
                    notes = change.notes,
                    outsourceable = change.outsourceable,
                    aiTarget = change.aiTarget,
                )
            }
            if (change.checklistChanged) {
                repo.replaceRequirements(t.id, NoteMerge.toEntities(t.id, change.requirements))
            }
            repo.log(
                "note",
                "External note edit applied (${(change.fieldsChanged + if (change.checklistChanged) setOf("checklist") else emptySet()).joinToString()})",
                t.id
            )
        }
        return change
    }

    private suspend fun writeContent(t: TimerWithRequirements, uri: Uri): Boolean {
        val now = System.currentTimeMillis()
        val timer = t.timer
        val link = Targets.canonical(timer.sourceType, timer.sourceValue)
        val label = Targets.displayLabel(context, timer.sourceType, timer.sourceValue, timer.sourceLabel)
        val text = NoteMarkdown.render(t, link, label, now)
        val ok = writeText(uri, text)
        if (ok) {
            repo.mutate(timer.id) { it.copy(noteUri = uri.toString(), noteLastWritten = text, noteSyncedAt = now) }
        }
        return ok
    }

    // ------------------------------------------------------------------ plain files

    /** Creates or overwrites a text file in the chosen folder (used for update_request.txt). */
    suspend fun writeFolderFile(name: String, text: String): Uri? = withContext(Dispatchers.IO) {
        val folder = folder() ?: return@withContext null
        val uri = folder.findFile(name)?.uri
            ?: folder.createFile("application/octet-stream", name)?.uri
            ?: return@withContext null
        if (writeText(uri, text)) uri else null
    }

    fun shareIntent(t: TimerWithRequirements): Intent {
        val timer = t.timer
        val link = Targets.canonical(timer.sourceType, timer.sourceValue)
        val label = Targets.displayLabel(context, timer.sourceType, timer.sourceValue, timer.sourceLabel)
        val text = NoteMarkdown.render(t, link, label, System.currentTimeMillis())
            .substringAfter("\n---\n", missingDelimiterValue = "") // drop YAML for apps like Keep
            .ifBlank { NoteMarkdown.render(t, link, label, System.currentTimeMillis()) }
            .trim()
        val send = Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_SUBJECT, timer.title)
            .putExtra(Intent.EXTRA_TITLE, timer.title)
            .putExtra(Intent.EXTRA_TEXT, text)
        return Intent.createChooser(send, "Export note to…")
    }

    private fun exists(uri: Uri): Boolean =
        runCatching { DocumentFile.fromSingleUri(context, uri)?.exists() == true }.getOrDefault(false)

    private fun read(uri: Uri): String? = try {
        resolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
    } catch (e: Exception) {
        Log.w(TAG, "Read failed: $uri", e)
        null
    }

    private fun writeText(uri: Uri, text: String): Boolean {
        for (mode in arrayOf("wt", "w")) {
            try {
                resolver.openOutputStream(uri, mode)?.use { out ->
                    out.write(text.toByteArray(Charsets.UTF_8))
                    out.flush()
                }
                return true
            } catch (e: Exception) {
                Log.w(TAG, "Write ($mode) failed: $uri", e)
            }
        }
        return false
    }

    private companion object {
        const val TAG = "NoteSync"
    }
}
