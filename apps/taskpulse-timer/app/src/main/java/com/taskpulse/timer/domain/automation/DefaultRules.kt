package com.taskpulse.timer.domain.automation

import com.taskpulse.timer.data.model.TimerStatus

/** Practical starter rules. Seeded once; users can toggle, edit or delete them. */
object DefaultRules {
    const val AMBER = 0xFFFFB300.toInt()
    const val RED = 0xFFE53935.toInt()

    val all: List<Rule> = listOf(
        Rule(
            name = "Auto-create linked note",
            trigger = Trigger(TriggerType.TIMER_CREATED),
            actions = listOf(Action(ActionType.SYNC_NOTE)),
            seedKey = "default_note_on_create",
            position = 1,
        ),
        Rule(
            name = "Shade timer on start",
            trigger = Trigger(TriggerType.TIMER_STARTED),
            actions = listOf(Action(ActionType.SET_NOTIFICATION, bool = true)),
            seedKey = "default_notification_on_start",
            position = 2,
        ),
        Rule(
            name = "Bubble when leaving source app",
            trigger = Trigger(TriggerType.SOURCE_APP_CLOSED),
            conditions = listOf(Condition(ConditionType.STATUS_IS, status = TimerStatus.ACTIVE)),
            actions = listOf(Action(ActionType.SET_BUBBLE, bool = true)),
            seedKey = "default_bubble_on_leave_source",
            position = 3,
        ),
        Rule(
            name = "Outsource nudge at 5 min",
            trigger = Trigger(TriggerType.TIME_REMAINING, minutes = 5),
            conditions = listOf(Condition(ConditionType.OUTSOURCEABLE_IS, bool = true)),
            actions = listOf(Action(ActionType.NOTIFY_OUTSOURCE)),
            seedKey = "default_outsource_at_5",
            position = 4,
        ),
        Rule(
            name = "Wrap up on completion",
            trigger = Trigger(TriggerType.TIMER_COMPLETED),
            actions = listOf(
                Action(ActionType.SYNC_NOTE),
                Action(ActionType.LOG_EVENT, text = "Timer finished"),
                Action(ActionType.SET_BUBBLE, bool = false),
            ),
            seedKey = "default_wrap_up",
            position = 5,
        ),
        Rule(
            name = "Refresh after external note edit",
            trigger = Trigger(TriggerType.NOTE_MODIFIED_EXTERNALLY),
            actions = listOf(Action(ActionType.REFRESH_SURFACES)),
            seedKey = "default_refresh_on_note_edit",
            position = 6,
        ),
        Rule(
            name = "Amber at 10 min",
            trigger = Trigger(TriggerType.TIME_REMAINING, minutes = 10),
            actions = listOf(Action(ActionType.SET_URGENCY_COLOR, color = AMBER)),
            seedKey = "default_amber_10",
            position = 7,
        ),
        Rule(
            name = "Red at 2 min",
            trigger = Trigger(TriggerType.TIME_REMAINING, minutes = 2),
            actions = listOf(Action(ActionType.SET_URGENCY_COLOR, color = RED), Action(ActionType.VIBRATE)),
            seedKey = "default_red_2",
            position = 8,
        ),
        Rule(
            name = "Hide bubble back in source app",
            enabled = false,
            trigger = Trigger(TriggerType.SOURCE_APP_OPENED),
            actions = listOf(Action(ActionType.SET_BUBBLE, bool = false)),
            seedKey = "default_hide_bubble_in_source",
            position = 9,
        ),
    )
}
