package com.taskpulse.timer.outsource

import com.taskpulse.timer.data.db.TimerWithRequirements
import com.taskpulse.timer.util.TimeFmt
import java.time.ZoneId

/** Fills the user-editable outsource template with a timer's Room record. */
object PromptBuilder {

    val PLACEHOLDERS: List<Pair<String, String>> = listOf(
        "{{title}}" to "Task title",
        "{{reason}}" to "Why the task exists",
        "{{time_remaining}}" to "Remaining time, e.g. 12:30",
        "{{deadline}}" to "Deadline (readable)",
        "{{time_created}}" to "Created (ISO + readable)",
        "{{duration}}" to "Total timer length",
        "{{status}}" to "active / paused / …",
        "{{source}}" to "Source link / app / file",
        "{{requirements}}" to "Checklist with done state",
        "{{open_requirements}}" to "Only unfinished items",
        "{{notes}}" to "Constraints & notes",
        "{{ai_target}}" to "Preferred AI",
    )

    val DEFAULT_TEMPLATE: String = """
        You are taking over a time-boxed task for me. Give me something I can use immediately.

        ## Task
        **{{title}}**
        Reason / context: {{reason}}

        ## Timing
        - Time remaining: {{time_remaining}} (status: {{status}})
        - Deadline: {{deadline}}
        - Created: {{time_created}}
        - Timer length: {{duration}}

        ## Source
        {{source}}

        ## Requirements to complete
        {{requirements}}

        ## Constraints & notes
        {{notes}}

        ## What I need from you
        1. Complete as many open requirements as you can, in order.
        2. For anything you can't do directly, give exact step-by-step instructions.
        3. List any assumptions you made.
        Keep it tight — I have {{time_remaining}} left.
    """.trimIndent()

    fun build(
        template: String,
        t: TimerWithRequirements,
        sourceLine: String,
        now: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): String {
        val timer = t.timer
        val remaining = timer.remainingAt(now)
        val deadline = timer.deadlineAt(now)
        val reqs = t.requirements
        val reqText = if (reqs.isEmpty()) "- (none listed)" else reqs.joinToString("\n") { r ->
            "- [${if (r.done) "x" else " "}] ${r.label}" + if (r.link.isNotBlank()) " (link: ${r.link})" else ""
        }
        val openText = reqs.filterNot { it.done }.let { open ->
            if (open.isEmpty()) "- (all done)" else open.joinToString("\n") { r ->
                "- ${r.label}" + if (r.link.isNotBlank()) " (link: ${r.link})" else ""
            }
        }
        val values = mapOf(
            "{{title}}" to timer.title,
            "{{reason}}" to timer.reason.ifBlank { "(not given)" },
            "{{time_remaining}}" to TimeFmt.clock(remaining),
            "{{deadline}}" to (deadline?.let { TimeFmt.readable(it, zone) } ?: "n/a (${timer.status.label.lowercase()})"),
            "{{time_created}}" to "${TimeFmt.iso(timer.createdAt, zone)} (${TimeFmt.readable(timer.createdAt, zone)})",
            "{{duration}}" to TimeFmt.human(timer.durationMs),
            "{{status}}" to timer.status.yaml,
            "{{source}}" to sourceLine.ifBlank { "(no source attached)" },
            "{{requirements}}" to reqText,
            "{{open_requirements}}" to openText,
            "{{notes}}" to timer.notes.ifBlank { "(none)" },
            "{{ai_target}}" to timer.aiTarget.label,
        )
        var out = template.ifBlank { DEFAULT_TEMPLATE }
        values.forEach { (k, v) -> out = out.replace(k, v) }
        return out.trim()
    }
}
