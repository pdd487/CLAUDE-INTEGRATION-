package com.taskpulse.timer.notes

import com.taskpulse.timer.data.db.TimerWithRequirements
import com.taskpulse.timer.data.model.AiTarget
import com.taskpulse.timer.data.model.TimerStatus
import com.taskpulse.timer.util.TimeFmt
import java.time.ZoneId

data class ReqItem(val label: String, val done: Boolean, val link: String = "")

/**
 * A parsed note. Frontmatter and body values are kept apart so a three-way merge can tell which
 * side the user edited (Obsidian users tick body checkboxes; others edit YAML).
 */
data class NoteDoc(
    val taskpulseId: Long?,
    val frontTitle: String?,
    val bodyTitle: String?,
    val frontReason: String?,
    val bodyReason: String?,
    val frontNotes: String?,
    val bodyNotes: String?,
    val outsourceable: Boolean?,
    val aiTarget: AiTarget?,
    val status: TimerStatus?,
    val frontRequirements: List<ReqItem>?,
    val bodyRequirements: List<ReqItem>?,
)

object NoteMarkdown {
    const val FOOTER_PREFIX = "_Synced by TaskPulse Timer"

    fun fileName(id: Long, title: String): String {
        val slug = title.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').take(40).ifEmpty { "task" }
        return "taskpulse-$id-$slug.md"
    }

    /**
     * Renders the note. [sourceLink] is the canonical source link (see Targets.canonical) and
     * [sourceLabel] its display label; both are computed by the caller to keep this file pure Kotlin.
     */
    fun render(
        t: TimerWithRequirements,
        sourceLink: String,
        sourceLabel: String,
        now: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): String {
        val timer = t.timer
        val remaining = timer.remainingAt(now)
        val deadline = timer.deadlineAt(now)
        val reqs = t.requirements
        val sb = StringBuilder()
        sb.appendLine("---")
        sb.appendLine("taskpulse_id: ${timer.id}")
        sb.appendLine("title: ${YamlLite.quote(timer.title)}")
        sb.appendLine("time_created: ${TimeFmt.iso(timer.createdAt, zone)}")
        sb.appendLine("time_created_readable: ${YamlLite.quote(TimeFmt.readable(timer.createdAt, zone))}")
        sb.appendLine("reason: ${YamlLite.quote(timer.reason)}")
        sb.appendLine("outsourceable: ${timer.outsourceable}")
        sb.appendLine("ai_target: ${timer.aiTarget.yaml}")
        sb.appendLine("timer_duration: ${TimeFmt.compact(timer.durationMs)}")
        sb.appendLine("timer_duration_seconds: ${timer.durationMs / 1000}")
        sb.appendLine("time_remaining_seconds: ${remaining / 1000}")
        sb.appendLine("status: ${timer.status.yaml}")
        if (deadline != null) sb.appendLine("deadline: ${TimeFmt.iso(deadline, zone)}")
        timer.finishedAt?.let { sb.appendLine("finished_at: ${TimeFmt.iso(it, zone)}") }
        if (sourceLink.isNotEmpty()) {
            sb.appendLine("source:")
            sb.appendLine("  type: ${timer.sourceType.yaml}")
            sb.appendLine("  label: ${YamlLite.quote(sourceLabel)}")
            sb.appendLine("  uri: ${YamlLite.quote(sourceLink)}")
            sb.appendLine("  markdown: ${YamlLite.quote(mdLink(sourceLabel, sourceLink))}")
        } else {
            sb.appendLine("source: null")
        }
        if (reqs.isEmpty()) {
            sb.appendLine("requirements: []")
        } else {
            sb.appendLine("requirements:")
            reqs.forEach { r ->
                sb.appendLine("  - label: ${YamlLite.quote(r.label)}")
                sb.appendLine("    done: ${r.done}")
                if (r.link.isNotBlank()) sb.appendLine("    link: ${YamlLite.quote(r.link)}")
            }
        }
        sb.appendLine("notes: ${YamlLite.quote(timer.notes)}")
        sb.appendLine("updated_at: ${TimeFmt.iso(now, zone)}")
        sb.appendLine("---")
        sb.appendLine()
        sb.appendLine("# ${timer.title}")
        sb.appendLine()
        sb.appendLine("**Reason:** ${timer.reason.replace('\n', ' ')}")
        sb.appendLine()
        sb.appendLine(
            "**Status:** ${timer.status.label} · **Remaining:** ${TimeFmt.clock(remaining)} of " +
                "${TimeFmt.human(timer.durationMs)}" +
                (deadline?.let { " · **Deadline:** ${TimeFmt.readable(it, zone)}" } ?: "")
        )
        sb.appendLine(
            "**Outsourceable:** ${if (timer.outsourceable) "yes (${timer.aiTarget.label})" else "no"} · " +
                "**Created:** ${TimeFmt.readable(timer.createdAt, zone)}"
        )
        sb.appendLine()
        sb.appendLine("## Source")
        sb.appendLine(if (sourceLink.isNotEmpty()) mdLink(sourceLabel, sourceLink) else "_None_")
        sb.appendLine()
        sb.appendLine("## Requirements")
        if (reqs.isEmpty()) sb.appendLine("_None yet — add `- [ ] item` lines here._")
        reqs.forEach { r ->
            sb.append("- [").append(if (r.done) "x" else " ").append("] ").append(r.label.replace('\n', ' '))
            if (r.link.isNotBlank()) sb.append(" → [open](").append(r.link).append(")")
            sb.appendLine()
        }
        sb.appendLine()
        sb.appendLine("## Notes")
        sb.appendLine(timer.notes.ifBlank { "" })
        sb.appendLine()
        sb.appendLine("$FOOTER_PREFIX · ${TimeFmt.readable(now, zone)}_")
        return sb.toString()
    }

    private fun mdLink(label: String, link: String): String {
        val l = label.ifBlank { link }.replace("[", "(").replace("]", ")")
        val target = if (link.contains(' ') || link.contains(')')) "<$link>" else link
        return "[$l]($target)"
    }

    fun parse(content: String): NoteDoc {
        val normalized = content.replace("\r\n", "\n")
        var front: Map<String, Any?> = emptyMap()
        var body = normalized
        if (normalized.startsWith("---\n")) {
            val end = normalized.indexOf("\n---", 4)
            if (end > 0) {
                front = runCatching { YamlLite.parse(normalized.substring(4, end)) }.getOrDefault(emptyMap())
                body = normalized.substring(end + 4).removePrefix("\n")
            }
        }

        val frontReqs = YamlLite.asList(front["requirements"])?.mapNotNull { item ->
            when (item) {
                is Map<*, *> -> {
                    @Suppress("UNCHECKED_CAST")
                    val m = item as Map<String, Any?>
                    val label = YamlLite.asString(m["label"]) ?: return@mapNotNull null
                    ReqItem(
                        label = label,
                        done = YamlLite.asBool(m["done"]) ?: false,
                        link = YamlLite.asString(m["link"]).orEmpty(),
                    )
                }
                is String -> ReqItem(item, false)
                else -> null
            }
        } ?: if (front.containsKey("requirements")) emptyList() else null

        val sections = sections(body)
        val bodyTitle = body.lineSequence().firstOrNull { it.startsWith("# ") }?.removePrefix("# ")?.trim()
        val bodyReason = body.lineSequence().firstOrNull { it.startsWith("**Reason:**") }
            ?.removePrefix("**Reason:**")?.trim()
        val bodyReqs = sections["requirements"]?.let { parseChecklist(it) }
        val bodyNotes = sections["notes"]?.let { lines ->
            lines.filterNot { it.startsWith(FOOTER_PREFIX) }.joinToString("\n").trim()
        }

        return NoteDoc(
            taskpulseId = YamlLite.asString(front["taskpulse_id"])?.toLongOrNull(),
            frontTitle = YamlLite.asString(front["title"]),
            bodyTitle = bodyTitle,
            frontReason = YamlLite.asString(front["reason"]),
            bodyReason = bodyReason,
            frontNotes = YamlLite.asString(front["notes"]),
            bodyNotes = bodyNotes,
            outsourceable = YamlLite.asBool(front["outsourceable"]),
            aiTarget = AiTarget.fromYaml(YamlLite.asString(front["ai_target"])),
            status = TimerStatus.fromYaml(YamlLite.asString(front["status"])),
            frontRequirements = frontReqs,
            bodyRequirements = bodyReqs,
        )
    }

    /** Lines under each "## Heading", keyed by lowercase heading. */
    private fun sections(body: String): Map<String, List<String>> {
        val out = LinkedHashMap<String, MutableList<String>>()
        var current: MutableList<String>? = null
        for (line in body.lines()) {
            if (line.startsWith("## ")) {
                current = mutableListOf()
                out[line.removePrefix("## ").trim().lowercase()] = current
            } else if (line.startsWith("# ")) {
                current = null
            } else {
                current?.add(line)
            }
        }
        return out
    }

    private val checkRegex = Regex("^\\s*[-*+]\\s+\\[([ xX])]\\s+(.*)$")
    private val trailingLink = Regex("\\s*(?:→|->|—|–|-)?\\s*\\[([^\\]]*)]\\((<[^>]*>|[^)]*)\\)\\s*$")
    private val wholeLink = Regex("^\\[([^\\]]+)]\\((<[^>]*>|[^)]*)\\)$")

    fun parseChecklist(lines: List<String>): List<ReqItem> = lines.mapNotNull { line ->
        val m = checkRegex.matchEntire(line) ?: return@mapNotNull null
        val done = m.groupValues[1].equals("x", ignoreCase = true)
        var text = m.groupValues[2].trim()
        var link = ""
        val whole = wholeLink.matchEntire(text)
        if (whole != null) {
            text = whole.groupValues[1].trim()
            link = whole.groupValues[2].removeSurrounding("<", ">")
        } else {
            val t = trailingLink.find(text)
            if (t != null && t.range.first > 0) {
                link = t.groupValues[2].removeSurrounding("<", ">")
                text = text.substring(0, t.range.first).trim()
            }
        }
        if (text.isEmpty()) null else ReqItem(text, done, link.trim())
    }
}
