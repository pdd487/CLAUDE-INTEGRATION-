package com.taskpulse.timer.notes

import com.taskpulse.timer.data.db.RequirementEntity
import com.taskpulse.timer.data.db.TimerWithRequirements
import com.taskpulse.timer.data.model.AiTarget

/** What an external note edit changed. */
data class ExternalChange(
    val title: String,
    val reason: String,
    val notes: String,
    val outsourceable: Boolean,
    val aiTarget: AiTarget,
    val requirements: List<ReqItem>,
    val fieldsChanged: Set<String>,
    val checklistChanged: Boolean,
    val outsourceableBecameTrue: Boolean,
) {
    val anyChange: Boolean get() = fieldsChanged.isNotEmpty() || checklistChanged
}

/**
 * Three-way merge between the note as TaskPulse last wrote it ([base]), the note on disk now
 * ([current]) and the timer row ([timer]). For each field, a side that differs from the base wins;
 * frontmatter is checked before the body. Fields nobody touched keep the database value.
 */
object NoteMerge {

    fun merge(timer: TimerWithRequirements, base: NoteDoc?, current: NoteDoc): ExternalChange {
        val t = timer.timer
        val dbReqs = timer.requirements.map { ReqItem(it.label, it.done, it.link) }

        val title = pick(current.frontTitle, base?.frontTitle, current.bodyTitle, base?.bodyTitle, t.title)
            .ifBlank { t.title }
        val reason = pick(current.frontReason, base?.frontReason, current.bodyReason, base?.bodyReason, t.reason)
        val notes = pick(current.frontNotes, base?.frontNotes, current.bodyNotes, base?.bodyNotes, t.notes)
        val outsourceable = pickSingle(current.outsourceable, base?.outsourceable, t.outsourceable)
        val ai = pickSingle(current.aiTarget, base?.aiTarget, t.aiTarget)
        val reqs = pick(
            current.frontRequirements, base?.frontRequirements,
            current.bodyRequirements, base?.bodyRequirements, dbReqs
        )

        val changed = buildSet {
            if (title != t.title) add("title")
            if (reason != t.reason) add("reason")
            if (notes != t.notes) add("notes")
            if (outsourceable != t.outsourceable) add("outsourceable")
            if (ai != t.aiTarget) add("ai_target")
        }
        return ExternalChange(
            title = title,
            reason = reason,
            notes = notes,
            outsourceable = outsourceable,
            aiTarget = ai,
            requirements = reqs,
            fieldsChanged = changed,
            checklistChanged = reqs != dbReqs,
            outsourceableBecameTrue = outsourceable && !t.outsourceable,
        )
    }

    private fun <T> pick(curFront: T?, baseFront: T?, curBody: T?, baseBody: T?, existing: T): T {
        if (baseFront == null && baseBody == null) {
            // No base (first sync of a hand-made or re-linked note): trust what is on disk.
            return curFront ?: curBody ?: existing
        }
        if (curFront != null && curFront != baseFront) return curFront
        if (curBody != null && curBody != baseBody) return curBody
        return existing
    }

    private fun <T> pickSingle(cur: T?, base: T?, existing: T): T =
        if (cur != null && cur != base) cur else existing

    fun toEntities(timerId: Long, items: List<ReqItem>): List<RequirementEntity> =
        items.mapIndexed { i, r -> RequirementEntity(timerId = timerId, position = i, label = r.label, done = r.done, link = r.link) }
}
