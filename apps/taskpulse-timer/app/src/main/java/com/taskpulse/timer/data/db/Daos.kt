package com.taskpulse.timer.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import com.taskpulse.timer.data.model.TimerStatus
import kotlinx.coroutines.flow.Flow

private const val TIMER_ORDER = """
    ORDER BY CASE status
        WHEN 'ACTIVE' THEN 0 WHEN 'PAUSED' THEN 1 WHEN 'READY' THEN 2 ELSE 3 END,
        CASE WHEN status = 'ACTIVE' THEN endAtEpochMs ELSE NULL END ASC,
        createdAt DESC
"""

@Dao
interface TimerDao {
    @Transaction
    @Query("SELECT * FROM timers $TIMER_ORDER")
    fun observeAll(): Flow<List<TimerWithRequirements>>

    @Transaction
    @Query("SELECT * FROM timers $TIMER_ORDER")
    suspend fun getAll(): List<TimerWithRequirements>

    @Transaction
    @Query("SELECT * FROM timers WHERE id = :id")
    fun observe(id: Long): Flow<TimerWithRequirements?>

    @Transaction
    @Query("SELECT * FROM timers WHERE id = :id")
    suspend fun get(id: Long): TimerWithRequirements?

    @Query("SELECT * FROM timers WHERE id = :id")
    suspend fun getTimer(id: Long): TimerEntity?

    @Transaction
    @Query("SELECT * FROM timers WHERE status IN (:statuses) $TIMER_ORDER")
    suspend fun getByStatus(statuses: List<TimerStatus>): List<TimerWithRequirements>

    @Query("SELECT * FROM timers WHERE noteUri IS NOT NULL")
    suspend fun getWithNotes(): List<TimerEntity>

    @Insert
    suspend fun insert(timer: TimerEntity): Long

    @Update
    suspend fun update(timer: TimerEntity)

    @Query("DELETE FROM timers WHERE id = :id")
    suspend fun delete(id: Long)

    @Insert
    suspend fun insertRequirements(items: List<RequirementEntity>)

    @Update
    suspend fun updateRequirement(item: RequirementEntity)

    @Query("SELECT * FROM requirements WHERE id = :id")
    suspend fun getRequirement(id: Long): RequirementEntity?

    @Query("DELETE FROM requirements WHERE timerId = :timerId")
    suspend fun deleteRequirementsFor(timerId: Long)

    @Transaction
    suspend fun replaceRequirements(timerId: Long, items: List<RequirementEntity>) {
        deleteRequirementsFor(timerId)
        if (items.isNotEmpty()) {
            insertRequirements(items.mapIndexed { i, r -> r.copy(id = 0, timerId = timerId, position = i) })
        }
    }
}

@Dao
interface RuleDao {
    @Query("SELECT * FROM automation_rules ORDER BY position, id")
    fun observeAll(): Flow<List<AutomationRuleEntity>>

    @Query("SELECT * FROM automation_rules ORDER BY position, id")
    suspend fun getAll(): List<AutomationRuleEntity>

    @Query("SELECT * FROM automation_rules WHERE enabled = 1 ORDER BY position, id")
    suspend fun getEnabled(): List<AutomationRuleEntity>

    @Query("SELECT * FROM automation_rules WHERE id = :id")
    suspend fun get(id: Long): AutomationRuleEntity?

    @Query("SELECT * FROM automation_rules WHERE seedKey = :key LIMIT 1")
    suspend fun getBySeed(key: String): AutomationRuleEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(rule: AutomationRuleEntity): Long

    @Query("UPDATE automation_rules SET enabled = :enabled WHERE id = :id")
    suspend fun setEnabled(id: Long, enabled: Boolean)

    @Query("DELETE FROM automation_rules WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("SELECT COALESCE(MAX(position), 0) FROM automation_rules")
    suspend fun maxPosition(): Int
}

@Dao
interface ChangeLogDao {
    @Insert
    suspend fun insert(entry: ChangeLogEntity)

    @Query("SELECT * FROM change_log ORDER BY at DESC, id DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<ChangeLogEntity>>

    @Query("DELETE FROM change_log WHERE id NOT IN (SELECT id FROM change_log ORDER BY at DESC, id DESC LIMIT :keep)")
    suspend fun trim(keep: Int)

    @Query("DELETE FROM change_log")
    suspend fun clear()
}

@Dao
interface FeedbackDao {
    @Query("SELECT * FROM feedback ORDER BY at DESC")
    fun observeAll(): Flow<List<FeedbackEntity>>

    @Query("SELECT * FROM feedback WHERE archived = 0 ORDER BY at ASC")
    suspend fun getActive(): List<FeedbackEntity>

    @Query("SELECT * FROM feedback WHERE archived = 0 ORDER BY at ASC")
    fun observeActive(): Flow<List<FeedbackEntity>>

    @Insert
    suspend fun insert(item: FeedbackEntity): Long

    @Query("UPDATE feedback SET archived = 1, archivedAt = :at WHERE archived = 0")
    suspend fun archiveAll(at: Long)

    @Query("DELETE FROM feedback WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM feedback WHERE archived = 1")
    suspend fun deleteArchived()
}

@Dao
interface WidgetConfigDao {
    @Query("SELECT * FROM widget_configs WHERE appWidgetId = :id")
    suspend fun get(id: Int): WidgetConfigEntity?

    @Query("SELECT * FROM widget_configs")
    fun observeAll(): Flow<List<WidgetConfigEntity>>

    @Upsert
    suspend fun upsert(config: WidgetConfigEntity)

    @Query("DELETE FROM widget_configs WHERE appWidgetId = :id")
    suspend fun delete(id: Int)
}
