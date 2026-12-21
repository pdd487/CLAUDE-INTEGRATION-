package com.taskpulse.timer

import com.taskpulse.timer.data.db.FeedbackEntity
import com.taskpulse.timer.data.db.RequirementEntity
import com.taskpulse.timer.data.db.TimerEntity
import com.taskpulse.timer.data.db.TimerWithRequirements
import com.taskpulse.timer.data.model.TimerStatus
import com.taskpulse.timer.domain.automation.DefaultRules
import com.taskpulse.timer.domain.automation.RuleCodec
import com.taskpulse.timer.domain.automation.describe
import com.taskpulse.timer.feedback.BuildInfo
import com.taskpulse.timer.feedback.UpdateRequestFormatter
import com.taskpulse.timer.outsource.PromptBuilder
import com.taskpulse.timer.util.TimeFmt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

class LogicTest {

    @Test fun parsesDurations() {
        assertEquals(25 * 60_000L, TimeFmt.parseDuration("25"))
        assertEquals(25 * 60_000L, TimeFmt.parseDuration("25m"))
        assertEquals(90 * 60_000L, TimeFmt.parseDuration("1h 30m"))
        assertEquals(90_000L, TimeFmt.parseDuration("90s"))
        assertEquals(45 * 60_000L, TimeFmt.parseDuration("45:00"))
        assertEquals(3_600_000L + 60_000L + 1_000L, TimeFmt.parseDuration("1:01:01"))
        assertEquals(null, TimeFmt.parseDuration("soon"))
        assertEquals("1:05:00", TimeFmt.clock(65 * 60_000L))
        assertEquals("04:59", TimeFmt.clock(299_000L))
        assertEquals("1h 30m", TimeFmt.human(90 * 60_000L))
    }

    @Test fun timerMath() {
        val now = 1_000_000L
        val t = TimerEntity(title = "x", durationMs = 600_000, remainingMs = 600_000,
            status = TimerStatus.ACTIVE, endAtEpochMs = now + 150_000)
        assertEquals(150_000L, t.remainingAt(now))
        assertEquals(0.75f, t.progressAt(now), 0.001f)
        assertEquals(0L, t.remainingAt(now + 999_999))
        assertEquals(setOf(10, 5), t.copy(firedThresholds = "10,5").firedSet())
    }

    @Test fun defaultRulesRoundTripThroughJson() {
        for (rule in DefaultRules.all) {
            val back = RuleCodec.fromEntity(RuleCodec.toEntity(rule))!!
            assertEquals(rule, back)
        }
        assertEquals(9, DefaultRules.all.size)
        assertEquals(DefaultRules.all.size, DefaultRules.all.mapNotNull { it.seedKey }.toSet().size)
        assertTrue(DefaultRules.all[3].describe().startsWith("IF time remaining ≤ 5 min AND"))
    }

    @Test fun promptFillsEveryPlaceholder() {
        val now = 1_766_340_000_000L
        val t = TimerWithRequirements(
            TimerEntity(id = 1, title = "Quote spindle rebuild", reason = "Customer waiting", notes = "Budget 2k",
                durationMs = 1_800_000, remainingMs = 1_800_000, status = TimerStatus.ACTIVE,
                endAtEpochMs = now + 300_000, createdAt = now - 1_500_000),
            listOf(RequirementEntity(1, 1, 0, "Find part numbers", true), RequirementEntity(2, 1, 1, "Email vendor", false, "https://mail.test"))
        )
        val template = PromptBuilder.PLACEHOLDERS.joinToString("\n") { it.first }
        val out = PromptBuilder.build(template, t, "URL: vendor — https://v.test", now, ZoneId.of("UTC"))
        assertFalse(out.contains("{{"))
        assertTrue(out.contains("05:00"))
        assertTrue(out.contains("- [x] Find part numbers"))
        assertTrue(out.contains("- Email vendor (link: https://mail.test)"))
        assertTrue(PromptBuilder.build(PromptBuilder.DEFAULT_TEMPLATE, t, "", now).contains("Quote spindle rebuild"))
    }

    @Test fun updateRequestGroupsByCategory() {
        val info = BuildInfo("TaskPulse Timer", "1.0.0", 1, "com.taskpulse.timer", 35, "15", "Google Pixel 8", 1)
        val items = listOf(
            FeedbackEntity(1, 1_000, "Bug", "Bubble jumps\nwhen rotating"),
            FeedbackEntity(2, 2_000, "Widget", "Bigger digits"),
            FeedbackEntity(3, 3_000, "Odd", "Uncategorized thing"),
        )
        val text = UpdateRequestFormatter.format(items, info, 4_000)
        assertTrue(text.contains(UpdateRequestFormatter.INSTRUCTION))
        assertTrue(text.contains("Android: 15 (API 35)"))
        assertTrue(text.indexOf("--- Widget (1) ---") < text.indexOf("--- Bug (1) ---"))
        assertTrue(text.contains("--- General (1) ---"))
        assertTrue(text.contains("   when rotating"))
        assertTrue(text.contains("Open items: 3"))
    }
}
