package com.taskpulse.timer.data.db

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation
import com.taskpulse.timer.data.model.AiTarget
import com.taskpulse.timer.data.model.AlertMode
import com.taskpulse.timer.data.model.ProgressStyle
import com.taskpulse.timer.data.model.SourceType
import com.taskpulse.timer.data.model.TimerStatus
import com.taskpulse.timer.data.model.WidgetFont

@Entity(tableName = "timers")
data class TimerEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val reason: String = "",
    val notes: String = "",
    /** Total length including any time added with +5m / +10m / snooze. */
    val durationMs: Long,
    /** Remaining time while READY / PAUSED (authoritative only when not ACTIVE). */
    val remainingMs: Long,
    /** Wall-clock end time while ACTIVE. Wall clock survives reboots; elapsedRealtime does not. */
    val endAtEpochMs: Long? = null,
    val status: TimerStatus = TimerStatus.READY,
    val createdAt: Long = System.currentTimeMillis(),
    val startedAt: Long? = null,
    val finishedAt: Long? = null,
    val sourceType: SourceType = SourceType.NONE,
    val sourceValue: String = "",
    val sourceLabel: String = "",
    val outsourceable: Boolean = false,
    val aiTarget: AiTarget = AiTarget.EITHER,
    val notificationEnabled: Boolean = true,
    val bubbleEnabled: Boolean = false,
    val alertMode: AlertMode = AlertMode.ALERT_ON_COMPLETE,
    val soundUri: String? = null,
    val vibrate: Boolean = true,
    /** Set by "change widget color / urgency" automation actions; null = configured colors. */
    val urgencyColor: Int? = null,
    /** Comma-separated minute thresholds already fired during the current run. */
    val firedThresholds: String = "",
    val noteUri: String? = null,
    /** Exact text TaskPulse last wrote to the note; the base for three-way merges. */
    val noteLastWritten: String? = null,
    val noteSyncedAt: Long? = null,
    val outsourcedAt: Long? = null,
) {
    fun remainingAt(now: Long): Long =
        if (status == TimerStatus.ACTIVE && endAtEpochMs != null) (endAtEpochMs - now).coerceAtLeast(0)
        else remainingMs.coerceAtLeast(0)

    /** Absolute deadline: real end when running, projected end when paused/ready. */
    fun deadlineAt(now: Long): Long? = when (status) {
        TimerStatus.ACTIVE -> endAtEpochMs
        TimerStatus.PAUSED, TimerStatus.READY -> now + remainingMs
        else -> null
    }

    fun progressAt(now: Long): Float {
        if (durationMs <= 0) return 0f
        val elapsed = durationMs - remainingAt(now)
        return (elapsed.toFloat() / durationMs).coerceIn(0f, 1f)
    }

    fun firedSet(): Set<Int> =
        firedThresholds.split(',').mapNotNull { it.trim().toIntOrNull() }.toSet()

    val hasSource: Boolean get() = sourceType != SourceType.NONE && sourceValue.isNotBlank()
}

@Entity(
    tableName = "requirements",
    foreignKeys = [
        ForeignKey(
            entity = TimerEntity::class,
            parentColumns = ["id"],
            childColumns = ["timerId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("timerId")]
)
data class RequirementEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timerId: Long,
    val position: Int,
    val label: String,
    val done: Boolean = false,
    /** Canonical link: https://…, android-app://pkg, tel:, geo:, content://…, or any deep link. */
    val link: String = "",
)

data class TimerWithRequirements(
    @Embedded val timer: TimerEntity,
    @Relation(parentColumn = "id", entityColumn = "timerId")
    val requirementsUnsorted: List<RequirementEntity>,
) {
    val requirements: List<RequirementEntity> get() = requirementsUnsorted.sortedBy { it.position }
    val id: Long get() = timer.id
}

@Entity(tableName = "automation_rules")
data class AutomationRuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val enabled: Boolean = true,
    val triggerJson: String,
    val conditionsJson: String,
    val actionsJson: String,
    /** Stable key for pre-seeded rules so seeding never duplicates them. */
    val seedKey: String? = null,
    val position: Int = 0,
    val createdAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "change_log", indices = [Index("at")])
data class ChangeLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val at: Long = System.currentTimeMillis(),
    val timerId: Long? = null,
    val kind: String,
    val message: String,
)

@Entity(tableName = "feedback")
data class FeedbackEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val at: Long = System.currentTimeMillis(),
    val category: String,
    val text: String,
    val archived: Boolean = false,
    val archivedAt: Long? = null,
)

@Entity(tableName = "widget_configs")
data class WidgetConfigEntity(
    @PrimaryKey val appWidgetId: Int,
    /** Null = follow the most urgent live timer automatically. */
    val timerId: Long? = null,
    val bgStartColor: Int = 0xFF0E7C86.toInt(),
    val bgEndColor: Int = 0xFF0A3D62.toInt(),
    val gradient: Boolean = true,
    val opacity: Float = 0.92f,
    val cornerRadiusDp: Float = 20f,
    val borderWidthDp: Float = 0f,
    val borderColor: Int = 0x66FFFFFF,
    val textColor: Int = 0xFFFFFFFF.toInt(),
    val accentColor: Int = 0xFFFFC857.toInt(),
    val font: WidgetFont = WidgetFont.SANS,
    val digitScale: Float = 1f,
    val progressStyle: ProgressStyle = ProgressStyle.RING,
    val showTitle: Boolean = true,
    val showCreated: Boolean = true,
    val showSource: Boolean = true,
    val showOutsource: Boolean = true,
    val showRequirements: Boolean = true,
    val showQuickAdd: Boolean = true,
    val showComplete: Boolean = true,
    val showToggles: Boolean = true,
    val showMeta: Boolean = true,
)
