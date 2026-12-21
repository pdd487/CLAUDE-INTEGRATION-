package com.taskpulse.timer.domain.automation

import android.content.Context
import android.util.Log
import com.taskpulse.timer.data.db.TimerWithRequirements
import com.taskpulse.timer.data.repo.RuleRepository
import com.taskpulse.timer.data.repo.TimerRepository
import com.taskpulse.timer.service.SystemEventMonitor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.coroutineContext

/**
 * The global If / Then engine.
 *
 * [dispatch] is the event bus entry point: it publishes the event on [events] (for the UI / log)
 * and evaluates rules synchronously in the caller's coroutine, so work started from a broadcast
 * receiver finishes before the receiver does. Timer-scoped events evaluate against that timer;
 * global events (unlock, DND) evaluate against every live timer.
 */
class AutomationEngine(
    private val context: Context,
    private val rules: RuleRepository,
    private val timers: TimerRepository,
    scope: CoroutineScope,
    executorProvider: () -> ActionExecutor,
) {
    private val executor by lazy(executorProvider)

    private val _events = MutableSharedFlow<AutomationEvent>(extraBufferCapacity = 64)
    val events: SharedFlow<AutomationEvent> = _events

    private val enabledRules: StateFlow<List<Rule>?> = rules.observeAll()
        .map { list -> list.filter { it.enabled } }
        .stateIn(scope, SharingStarted.Eagerly, null)

    private suspend fun currentRules(): List<Rule> = enabledRules.value ?: rules.getEnabled()

    /** Distinct TIME_REMAINING thresholds across enabled rules (minutes). */
    suspend fun thresholdMinutes(): List<Int> = currentRules()
        .filter { it.trigger.type == TriggerType.TIME_REMAINING }
        .map { it.trigger.minutes }
        .distinct()

    suspend fun dispatch(event: AutomationEvent) {
        _events.tryEmit(event)
        val depth = coroutineContext[Depth]?.value ?: 0
        if (depth >= MAX_DEPTH) {
            Log.w(TAG, "Rule chain too deep, dropping $event")
            return
        }
        val matching = currentRules().filter { matches(it.trigger, event) }
        if (matching.isEmpty()) return

        val targetIds: List<Long?> = when {
            event.timerId != null -> listOf(event.timerId)
            event.type.timerScoped -> emptyList()
            else -> timers.live().map { it.id }.ifEmpty { listOf(null) }
        }

        kotlinx.coroutines.withContext(Depth(depth + 1)) {
            for (rule in matching) {
                for (id in targetIds) {
                    val timer = id?.let { timers.get(it) }
                    if (id != null && timer == null) continue
                    if (!conditionsPass(rule.conditions, timer)) continue
                    timers.log("rule", "Rule \"${rule.name}\" fired: ${rule.describe()}", id)
                    for (action in rule.actions) {
                        try {
                            executor.execute(action, id, event)
                        } catch (t: Throwable) {
                            Log.e(TAG, "Action ${action.type} failed", t)
                            timers.log("rule", "Action ${action.type.label} failed: ${t.message}", id)
                        }
                    }
                }
            }
        }
    }

    /** Runs one rule now against a timer, ignoring its trigger (rule builder "Test" button). */
    suspend fun test(rule: Rule, timerId: Long?): Boolean {
        val timer = timerId?.let { timers.get(it) }
        if (!conditionsPass(rule.conditions, timer)) return false
        val event = AutomationEvent(rule.trigger.type, timerId, rule.trigger.minutes, rule.trigger.flag)
        timers.log("rule", "Testing \"${rule.name}\"", timerId)
        rule.actions.forEach { runCatching { executor.execute(it, timerId, event) } }
        return true
    }

    fun matches(trigger: Trigger, event: AutomationEvent): Boolean {
        if (trigger.type != event.type) return false
        return when (trigger.type) {
            TriggerType.TIME_REMAINING -> trigger.minutes == event.minutes
            TriggerType.DND_CHANGED -> trigger.flag == null || trigger.flag == event.flag
            else -> true
        }
    }

    fun conditionsPass(conditions: List<Condition>, t: TimerWithRequirements?): Boolean =
        conditions.all { evaluate(it, t) }

    private fun evaluate(c: Condition, t: TimerWithRequirements?): Boolean {
        if (c.type == ConditionType.DND_ACTIVE_IS) return SystemEventMonitor.isDndOn(context) == c.bool
        val timer = t?.timer ?: return false
        val remainingMin = timer.remainingAt(System.currentTimeMillis()) / 60_000.0
        return when (c.type) {
            ConditionType.OUTSOURCEABLE_IS -> timer.outsourceable == c.bool
            ConditionType.STATUS_IS -> timer.status == c.status
            ConditionType.REMAINING_AT_MOST -> remainingMin <= c.minutes
            ConditionType.REMAINING_AT_LEAST -> remainingMin >= c.minutes
            ConditionType.HAS_SOURCE -> timer.hasSource == c.bool
            ConditionType.NOTIFICATION_ENABLED_IS -> timer.notificationEnabled == c.bool
            ConditionType.BUBBLE_ENABLED_IS -> timer.bubbleEnabled == c.bool
            ConditionType.AI_TARGET_IS -> timer.aiTarget == c.ai
            ConditionType.OPEN_REQUIREMENTS_AT_LEAST -> t.requirements.count { !it.done } >= c.count
            ConditionType.DND_ACTIVE_IS -> true
        }
    }

    /** Tracks rule-chain depth through the coroutine context to stop runaway loops. */
    private class Depth(val value: Int) : CoroutineContext.Element {
        companion object Key : CoroutineContext.Key<Depth>
        override val key: CoroutineContext.Key<*> get() = Key
    }

    private companion object {
        const val TAG = "AutomationEngine"
        const val MAX_DEPTH = 4
    }
}
