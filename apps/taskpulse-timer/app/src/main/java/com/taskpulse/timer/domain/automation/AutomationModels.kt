package com.taskpulse.timer.domain.automation

import com.taskpulse.timer.data.db.AutomationRuleEntity
import com.taskpulse.timer.data.model.AiTarget
import com.taskpulse.timer.data.model.TimerStatus
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** What kind of value a trigger / condition / action parameter takes, used by the rule builder UI. */
enum class ParamKind { NONE, BOOL, MINUTES, STATUS, COLOR, AI, INDEX, TEXT, OPTIONAL_BOOL }

// ---------------------------------------------------------------- IF

@Serializable
enum class TriggerType(val label: String, val param: ParamKind = ParamKind.NONE, val timerScoped: Boolean = true) {
    TIMER_CREATED("Timer created"),
    TIMER_STARTED("Timer started"),
    TIMER_PAUSED("Timer paused"),
    TIMER_RESUMED("Timer resumed"),
    TIMER_COMPLETED("Timer completes (done or expired)"),
    TIME_REMAINING("Time remaining hits threshold", ParamKind.MINUTES),
    MARKED_OUTSOURCEABLE("Task marked outsourceable"),
    SOURCE_APP_OPENED("Source app is opened"),
    SOURCE_APP_CLOSED("User switches away from source app"),
    SCREEN_UNLOCKED("Device screen unlocked", timerScoped = false),
    DND_CHANGED("Do Not Disturb changes", ParamKind.OPTIONAL_BOOL, timerScoped = false),
    NOTE_MODIFIED_EXTERNALLY("Note file modified externally"),
    CHECKLIST_UPDATED_EXTERNALLY("Note checklist item updated externally"),
}

@Serializable
data class Trigger(
    val type: TriggerType,
    /** TIME_REMAINING threshold in minutes (0 = expired). */
    val minutes: Int = 0,
    /** DND_CHANGED: true = turned on, false = turned off, null = any change. */
    val flag: Boolean? = null,
)

// ---------------------------------------------------------------- AND

@Serializable
enum class ConditionType(val label: String, val param: ParamKind) {
    OUTSOURCEABLE_IS("Task is outsourceable", ParamKind.BOOL),
    STATUS_IS("Timer status is", ParamKind.STATUS),
    REMAINING_AT_MOST("Time remaining ≤ (min)", ParamKind.MINUTES),
    REMAINING_AT_LEAST("Time remaining ≥ (min)", ParamKind.MINUTES),
    HAS_SOURCE("Has a source attached", ParamKind.BOOL),
    NOTIFICATION_ENABLED_IS("Shade timer enabled", ParamKind.BOOL),
    BUBBLE_ENABLED_IS("Bubble enabled", ParamKind.BOOL),
    DND_ACTIVE_IS("Do Not Disturb is on", ParamKind.BOOL),
    AI_TARGET_IS("Preferred AI is", ParamKind.AI),
    OPEN_REQUIREMENTS_AT_LEAST("Open requirements ≥", ParamKind.INDEX),
}

@Serializable
data class Condition(
    val type: ConditionType,
    val bool: Boolean = true,
    val minutes: Int = 5,
    val status: TimerStatus = TimerStatus.ACTIVE,
    val ai: AiTarget = AiTarget.CLAUDE,
    val count: Int = 1,
)

// ---------------------------------------------------------------- THEN

@Serializable
enum class ActionType(val label: String, val param: ParamKind) {
    SET_NOTIFICATION("Notification shade timer on / off", ParamKind.BOOL),
    SET_BUBBLE("Floating bubble show / hide", ParamKind.BOOL),
    SET_URGENCY_COLOR("Change widget urgency color", ParamKind.COLOR),
    CLEAR_URGENCY("Reset widget urgency color", ParamKind.NONE),
    SYNC_NOTE("Create / update linked note file", ParamKind.NONE),
    COPY_OUTSOURCE_PROMPT("Copy outsource prompt to clipboard", ParamKind.NONE),
    NOTIFY_OUTSOURCE("Notify: tap to send to Claude / Gemini", ParamKind.NONE),
    LAUNCH_SOURCE("Launch source app / URI", ParamKind.NONE),
    LAUNCH_REQUIREMENT("Launch requirement link (#)", ParamKind.INDEX),
    PLAY_SOUND("Play sound", ParamKind.NONE),
    VIBRATE("Vibrate", ParamKind.NONE),
    ADD_SNOOZE("Add snooze buffer (min)", ParamKind.MINUTES),
    LOG_EVENT("Log timestamp to activity log", ParamKind.TEXT),
    REFRESH_SURFACES("Refresh widget + notification", ParamKind.NONE),
    SHOW_ALERT("Show alert notification", ParamKind.TEXT),
}

@Serializable
data class Action(
    val type: ActionType,
    val bool: Boolean = true,
    val color: Int = 0xFFFFB300.toInt(),
    val minutes: Int = 5,
    /** 1-based requirement number for LAUNCH_REQUIREMENT. */
    val index: Int = 1,
    val text: String = "",
)

// ---------------------------------------------------------------- Rule

data class Rule(
    val id: Long = 0,
    val name: String,
    val enabled: Boolean = true,
    val trigger: Trigger,
    val conditions: List<Condition> = emptyList(),
    val actions: List<Action>,
    val seedKey: String? = null,
    val position: Int = 0,
)

/** One thing that happened; matched against rule triggers by [AutomationEngine]. */
data class AutomationEvent(
    val type: TriggerType,
    val timerId: Long? = null,
    val minutes: Int = 0,
    val flag: Boolean? = null,
    val at: Long = System.currentTimeMillis(),
)

object RuleCodec {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val conditionList = ListSerializer(Condition.serializer())
    private val actionList = ListSerializer(Action.serializer())

    fun toEntity(rule: Rule): AutomationRuleEntity = AutomationRuleEntity(
        id = rule.id,
        name = rule.name,
        enabled = rule.enabled,
        triggerJson = json.encodeToString(Trigger.serializer(), rule.trigger),
        conditionsJson = json.encodeToString(conditionList, rule.conditions),
        actionsJson = json.encodeToString(actionList, rule.actions),
        seedKey = rule.seedKey,
        position = rule.position,
    )

    /** Returns null for a row that no longer decodes (e.g. an enum value removed in an update). */
    fun fromEntity(e: AutomationRuleEntity): Rule? = runCatching {
        Rule(
            id = e.id,
            name = e.name,
            enabled = e.enabled,
            trigger = json.decodeFromString(Trigger.serializer(), e.triggerJson),
            conditions = json.decodeFromString(conditionList, e.conditionsJson),
            actions = json.decodeFromString(actionList, e.actionsJson),
            seedKey = e.seedKey,
            position = e.position,
        )
    }.getOrNull()
}

fun Trigger.describe(): String = when (type) {
    TriggerType.TIME_REMAINING -> if (minutes == 0) "timer expires (0 min left)" else "time remaining ≤ $minutes min"
    TriggerType.DND_CHANGED -> when (flag) {
        true -> "Do Not Disturb turns on"
        false -> "Do Not Disturb turns off"
        null -> "Do Not Disturb changes"
    }
    else -> type.label.replaceFirstChar { it.lowercase() }
}

fun Condition.describe(): String = when (type.param) {
    ParamKind.BOOL -> "${type.label.lowercase()} = $bool"
    ParamKind.STATUS -> "status = ${status.yaml}"
    ParamKind.MINUTES -> type.label.replace("(min)", "$minutes min").lowercase()
    ParamKind.AI -> "preferred AI = ${ai.label}"
    ParamKind.INDEX -> "${type.label.lowercase()} $count"
    else -> type.label.lowercase()
}

fun Action.describe(): String = when (type) {
    ActionType.SET_NOTIFICATION -> if (bool) "show shade timer" else "hide shade timer"
    ActionType.SET_BUBBLE -> if (bool) "show floating bubble" else "hide floating bubble"
    ActionType.SET_URGENCY_COLOR -> "widget color #%08X".format(color)
    ActionType.ADD_SNOOZE -> "add $minutes min snooze"
    ActionType.LAUNCH_REQUIREMENT -> "open requirement #$index link"
    ActionType.LOG_EVENT -> if (text.isBlank()) "log timestamp" else "log \"$text\""
    ActionType.SHOW_ALERT -> "alert \"${text.ifBlank { "Heads up" }}\""
    else -> type.label.replaceFirstChar { it.lowercase() }
}

fun Rule.describe(): String = buildString {
    append("IF ").append(trigger.describe())
    conditions.forEach { append(" AND ").append(it.describe()) }
    append(" → THEN ")
    append(actions.joinToString(", ") { it.describe() })
}
