package com.taskpulse.timer

import com.taskpulse.timer.data.db.RequirementEntity
import com.taskpulse.timer.data.db.TimerEntity
import com.taskpulse.timer.data.db.TimerWithRequirements
import com.taskpulse.timer.data.model.AiTarget
import com.taskpulse.timer.data.model.SourceType
import com.taskpulse.timer.data.model.TimerStatus
import com.taskpulse.timer.notes.NoteMarkdown
import com.taskpulse.timer.notes.NoteMerge
import com.taskpulse.timer.notes.ReqItem
import com.taskpulse.timer.notes.YamlLite
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

class NotesTest {
    private val zone = ZoneId.of("America/Detroit")
    private val now = 1_766_340_000_000L

    private fun sample(): TimerWithRequirements = TimerWithRequirements(
        TimerEntity(
            id = 7, title = "Fix coolant leak", reason = "Mazak #3 dripping: \"urgent\"", notes = "Use the new gasket",
            durationMs = 25 * 60_000L, remainingMs = 25 * 60_000L, endAtEpochMs = now + 10 * 60_000L,
            status = TimerStatus.ACTIVE, createdAt = now - 15 * 60_000L,
            sourceType = SourceType.URL, sourceValue = "https://example.com/wo/123",
            outsourceable = true, aiTarget = AiTarget.CLAUDE,
        ),
        listOf(
            RequirementEntity(1, 7, 0, "Get drawing", done = true, link = "https://example.com/dwg"),
            RequirementEntity(2, 7, 1, "Order gasket", done = false),
        )
    )

    @Test fun yamlParsesNestedListsAndQuotes() {
        val y = YamlLite.parse(
            """
            title: "A \"quoted\" title"
            plain: hello world # comment
            flag: true
            source:
              type: url
              uri: "https://x.test/a?b=c"
            requirements:
              - label: "One"
                done: false
                link: "tel:+15551234"
              - label: Two
                done: yes
            empty: []
            inline: [a, "b, c"]
            """.trimIndent()
        )
        assertEquals("A \"quoted\" title", y["title"])
        assertEquals("hello world", y["plain"])
        assertEquals(true, YamlLite.asBool(y["flag"]))
        assertEquals("https://x.test/a?b=c", YamlLite.asMap(y["source"])!!["uri"])
        val reqs = YamlLite.asList(y["requirements"])!!
        assertEquals(2, reqs.size)
        assertEquals("tel:+15551234", (reqs[0] as Map<*, *>)["link"])
        assertEquals("yes", (reqs[1] as Map<*, *>)["done"])
        assertEquals(emptyList<Any?>(), y["empty"])
        assertEquals(listOf("a", "b, c"), y["inline"])
    }

    @Test fun renderThenParseRoundTrips() {
        val t = sample()
        val text = NoteMarkdown.render(t, "https://example.com/wo/123", "Work order", now, zone)
        assertTrue(text.startsWith("---\n"))
        assertTrue(text.contains("status: active"))
        assertTrue(text.contains("outsourceable: true"))
        assertTrue(text.contains("- [x] Get drawing → [open](https://example.com/dwg)"))
        val doc = NoteMarkdown.parse(text)
        assertEquals(7L, doc.taskpulseId)
        assertEquals("Fix coolant leak", doc.frontTitle)
        assertEquals("Fix coolant leak", doc.bodyTitle)
        assertEquals("Mazak #3 dripping: \"urgent\"", doc.frontReason)
        assertEquals(true, doc.outsourceable)
        assertEquals(AiTarget.CLAUDE, doc.aiTarget)
        assertEquals(TimerStatus.ACTIVE, doc.status)
        val expected = listOf(ReqItem("Get drawing", true, "https://example.com/dwg"), ReqItem("Order gasket", false, ""))
        assertEquals(expected, doc.frontRequirements)
        assertEquals(expected, doc.bodyRequirements)
        assertEquals("Use the new gasket", doc.bodyNotes)
    }

    @Test fun noChangeWhenNoteUntouched() {
        val t = sample()
        val text = NoteMarkdown.render(t, "https://example.com/wo/123", "Work order", now, zone)
        val change = NoteMerge.merge(t, NoteMarkdown.parse(text), NoteMarkdown.parse(text))
        assertFalse(change.anyChange)
    }

    @Test fun bodyCheckboxEditWins() {
        val t = sample()
        val base = NoteMarkdown.render(t, "https://example.com/wo/123", "Work order", now, zone)
        val edited = base.replace("- [ ] Order gasket", "- [x] Order gasket")
            .replace("## Notes", "- [ ] Call vendor [vendor](tel:+15550000)\n\n## Notes")
        val change = NoteMerge.merge(t, NoteMarkdown.parse(base), NoteMarkdown.parse(edited))
        assertTrue(change.checklistChanged)
        assertEquals(
            listOf(
                ReqItem("Get drawing", true, "https://example.com/dwg"),
                ReqItem("Order gasket", true, ""),
                ReqItem("Call vendor", false, "tel:+15550000"),
            ),
            change.requirements
        )
    }

    @Test fun frontmatterEditsApply() {
        val t = sample()
        val base = NoteMarkdown.render(t, "https://example.com/wo/123", "Work order", now, zone)
        val edited = base.replace("title: \"Fix coolant leak\"", "title: \"Fix coolant leak on Mazak\"")
            .replace("outsourceable: true", "outsourceable: false")
            .replace("reason: \"Mazak #3 dripping: \\\"urgent\\\"\"", "reason: \"Leak got worse\"")
        val change = NoteMerge.merge(t, NoteMarkdown.parse(base), NoteMarkdown.parse(edited))
        assertEquals("Fix coolant leak on Mazak", change.title)
        assertEquals("Leak got worse", change.reason)
        assertFalse(change.outsourceable)
        assertEquals(setOf("title", "reason", "outsourceable"), change.fieldsChanged)
        assertFalse(change.checklistChanged)
    }

    @Test fun handWrittenNoteWithoutBaseIsTrusted() {
        val t = sample()
        val handmade = """
            ---
            title: Fresh title
            outsourceable: yes
            ---
            # Fresh title

            ## Requirements
            - [ ] Only item
        """.trimIndent()
        val change = NoteMerge.merge(t.copy(timer = t.timer.copy(outsourceable = false)), null, NoteMarkdown.parse(handmade))
        assertEquals("Fresh title", change.title)
        assertTrue(change.outsourceableBecameTrue)
        assertEquals(listOf(ReqItem("Only item", false)), change.requirements)
    }
}
