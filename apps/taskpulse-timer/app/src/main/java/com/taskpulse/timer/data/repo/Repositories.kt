package com.taskpulse.timer.data.repo

import androidx.room.withTransaction
import com.taskpulse.timer.data.db.AppDatabase
import com.taskpulse.timer.data.db.ChangeLogEntity
import com.taskpulse.timer.data.db.RequirementEntity
import com.taskpulse.timer.data.db.TimerEntity
import com.taskpulse.timer.data.db.TimerWithRequirements
import com.taskpulse.timer.data.model.TimerStatus
import com.taskpulse.timer.domain.automation.Rule
import com.taskpulse.timer.domain.automation.RuleCodec
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class TimerRepository(private val db: AppDatabase) {
    private val dao = db.timerDao()
    private val logDao = db.logDao()

    fun observeAll(): Flow<List<TimerWithRequirements>> = dao.observeAll()
    fun observe(id: Long): Flow<TimerWithRequirements?> = dao.observe(id)
    suspend fun getAll(): List<TimerWithRequirements> = dao.getAll()
    suspend fun get(id: Long): TimerWithRequirements? = dao.get(id)
    suspend fun getTimer(id: Long): TimerEntity? = dao.getTimer(id)
    suspend fun withStatus(vararg statuses: TimerStatus): List<TimerWithRequirements> = dao.getByStatus(statuses.toList())
    suspend fun live(): List<TimerWithRequirements> = withStatus(TimerStatus.ACTIVE, TimerStatus.PAUSED)
    suspend fun withNotes(): List<TimerEntity> = dao.getWithNotes()

    suspend fun insert(timer: TimerEntity, requirements: List<RequirementEntity>): Long = db.withTransaction {
        val id = dao.insert(timer)
        dao.replaceRequirements(id, requirements)
        id
    }

    suspend fun update(timer: TimerEntity) = dao.update(timer)

    /** Read-modify-write in one transaction. Returns the updated row, or null if it no longer exists. */
    suspend fun mutate(id: Long, block: (TimerEntity) -> TimerEntity): TimerEntity? = db.withTransaction {
        val current = dao.getTimer(id) ?: return@withTransaction null
        val next = block(current)
        if (next != current) dao.update(next)
        next
    }

    suspend fun replaceRequirements(timerId: Long, items: List<RequirementEntity>) =
        dao.replaceRequirements(timerId, items)

    suspend fun getRequirement(id: Long): RequirementEntity? = dao.getRequirement(id)
    suspend fun updateRequirement(item: RequirementEntity) = dao.updateRequirement(item)
    suspend fun delete(id: Long) = dao.delete(id)

    // ------------------------------------------------------------- change log

    fun observeLog(limit: Int = 300): Flow<List<ChangeLogEntity>> = logDao.observeRecent(limit)

    suspend fun log(kind: String, message: String, timerId: Long? = null) {
        logDao.insert(ChangeLogEntity(kind = kind, message = message, timerId = timerId))
        logDao.trim(KEEP_LOG)
    }

    suspend fun clearLog() = logDao.clear()

    private companion object {
        const val KEEP_LOG = 1000
    }
}

class RuleRepository(db: AppDatabase) {
    private val dao = db.ruleDao()

    fun observeAll(): Flow<List<Rule>> = dao.observeAll().map { list -> list.mapNotNull(RuleCodec::fromEntity) }
    suspend fun getAll(): List<Rule> = dao.getAll().mapNotNull(RuleCodec::fromEntity)
    suspend fun getEnabled(): List<Rule> = dao.getEnabled().mapNotNull(RuleCodec::fromEntity)
    suspend fun get(id: Long): Rule? = dao.get(id)?.let(RuleCodec::fromEntity)

    suspend fun save(rule: Rule): Long {
        val positioned = if (rule.id == 0L && rule.position == 0) rule.copy(position = dao.maxPosition() + 1) else rule
        return dao.upsert(RuleCodec.toEntity(positioned))
    }

    suspend fun setEnabled(id: Long, enabled: Boolean) = dao.setEnabled(id, enabled)
    suspend fun delete(id: Long) = dao.delete(id)

    /** Inserts any seeded rule that has never existed. Returns how many were added. */
    suspend fun seed(rules: List<Rule>): Int {
        var added = 0
        for (rule in rules) {
            val key = rule.seedKey ?: continue
            if (dao.getBySeed(key) == null) {
                dao.upsert(RuleCodec.toEntity(rule))
                added++
            }
        }
        return added
    }
}
