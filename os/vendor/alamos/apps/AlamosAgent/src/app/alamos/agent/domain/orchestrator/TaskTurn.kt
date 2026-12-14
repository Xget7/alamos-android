package app.alamos.agent.domain.orchestrator

import app.alamos.agent.domain.command.Plan
import app.alamos.agent.domain.executor.RunOutcome
import java.util.UUID

internal data class PlannedRun(val id: String, val plan: Plan, val presentation: TaskPresentation? = null)

internal data class TaskTurn(
    val request: String,
    val run: PlannedRun? = null,
    val check: CheckResult? = null,
    val reply: String? = null,
)

/**
 * The selected task of this user profile, kept in the [ledger].
 * The feed asks it for every request; every write goes to the ledger before the network call.
 */
internal class TaskHistory(
    private val ledger: TaskLedger = MemoryTaskLedger(),
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private var task: TaskRecord? = null
    private var session: String? = null
    private var nextId: String? = null

    val current: TaskRecord? get() = task

    fun adopt(taskId: String) {
        nextId = taskId
    }

    /** Loads the task and the session that the previous process left. */
    fun load(sessionId: String?, record: TaskRecord?) {
        session = sessionId
        task = record
    }

    /**
     * Admits one request. A request that names a task continues that task only while it is
     * selected; another selection makes the reply stale. The turn is written before it is
     * accepted, so a request without a durable turn never reaches the network.
     */
    fun add(request: UserRequest, intent: TaskIntent): Admission {
        val known = task
        val existing = known?.turn(request.id.key)
        if (existing != null) {
            if (existing.state != TurnState.DISPATCHED) return Admission.Replayed(existing.state)
            val sessionId = session() ?: return Admission.Unsaved
            return Admission.Accepted(asked(request, known, before = existing, sessionId = sessionId))
        }
        val target = when {
            intent == TaskIntent.NEW || intent == TaskIntent.WAKE -> null
            request.taskId != null -> known?.takeIf { it.id == request.taskId } ?: return Admission.Stale
            else -> known
        }
        val record = target ?: TaskRecord(nextId ?: UUID.randomUUID().toString(), request.id.source, clock(), emptyList())
        nextId = null
        return admit(request, record)
    }

    /** Replaces the request that a clarification answered, on the task that asked it. */
    fun revise(request: UserRequest): Admission {
        val known = task ?: return Admission.Stale
        if (request.taskId != null && request.taskId != known.id) return Admission.Stale
        if (known.turns.isEmpty()) return Admission.Stale
        val existing = known.turn(request.id.key)
        if (existing != null) return Admission.Replayed(existing.state)
        return admit(request, known.copy(turns = known.turns.dropLast(1)))
    }

    fun planned(requestId: String, run: PlannedRun) = update(requestId) {
        it.copy(runId = run.id, plan = run.plan, state = TurnState.PLANNED, presentation = run.presentation)
    }

    fun replied(requestId: String, message: String) =
        update(requestId) { it.copy(state = TurnState.DONE, reply = message) }

    fun received(requestId: String): Long? {
        update(requestId) { if (it.readAt == null) it.copy(readAt = clock()) else it }
        return task?.turn(requestId)?.readAt
    }

    fun running(requestId: String) = update(requestId) { it.copy(state = TurnState.RUNNING) }

    fun ended(requestId: String, outcome: RunOutcome, reached: Int) = update(requestId) {
        when (outcome) {
            RunOutcome.Done -> it.copy(state = TurnState.DONE, reached = reached)
            RunOutcome.Stopped -> it.copy(state = TurnState.STOPPED, reached = reached)
            is RunOutcome.Failed -> it.copy(
                state = TurnState.FAILED, reached = outcome.index, failure = outcome.reason,
            )
        }
    }

    fun checked(requestId: String, result: CheckResult) = update(requestId) { it.copy(check = result) }

    /** The user dismissed the task. A later request starts a new one. */
    fun select(taskId: String?) {
        runCatching { ledger.select(taskId) }
        nextId = null
        task = taskId?.let { runCatching { ledger.find(it) }.getOrNull() }
    }

    fun clear() {
        runCatching { ledger.select(null) }
        nextId = null
        task = null
    }

    /** Takes a saved plan into a new task, for a saved run or a probe. */
    fun saved(title: String, plan: Plan): UserRequest? {
        val request = UserRequest(RequestId(InputSource.CHAT, UUID.randomUUID().toString()), title, intent = TaskIntent.NEW)
        val accepted = when (val admission = add(request, TaskIntent.NEW)) {
            is Admission.Accepted -> admission.request
            is Admission.Replayed, Admission.Stale, Admission.Unsaved -> null
        } ?: return null
        planned(request.id.key, PlannedRun(request.id.key, plan))
        return accepted
    }

    /** Writes the turn before the request is sent. A ledger that fails means no request. */
    private fun admit(request: UserRequest, record: TaskRecord): Admission {
        val sessionId = session() ?: return Admission.Unsaved
        val turn = TurnRecord(request.id.key, request.text, request.id.source, clock())
        val bounded = bound(record.copy(turns = record.turns + turn))
        if (runCatching { ledger.save(bounded) }.isFailure) return Admission.Unsaved
        task = bounded
        return Admission.Accepted(asked(request, bounded, before = null, sessionId = sessionId))
    }

    private fun session(): String? = session ?: runCatching { ledger.sessionId() }.getOrNull()?.also { session = it }

    private fun asked(
        request: UserRequest,
        record: TaskRecord,
        before: TurnRecord?,
        sessionId: String,
    ): UserRequest {
        val turns = if (before == null) record.turns.dropLast(1) else record.turns.filter { it !== before }
        return request.copy(
            earlier = turns.map { TaskTurn(it.text, it.run, it.check, it.reply) },
            intent = request.intent,
            taskId = record.id,
            sessionId = sessionId,
        )
    }

    /** A write after dispatch keeps the run going when the ledger fails; the turn stays in memory. */
    private fun update(requestId: String, change: (TurnRecord) -> TurnRecord) {
        val record = task ?: return
        if (record.turn(requestId) == null) return
        val updated = bound(record.copy(turns = record.turns.map { if (it.requestId == requestId) change(it) else it }))
        task = updated
        runCatching { ledger.save(updated) }
    }

    private fun bound(record: TaskRecord): TaskRecord =
        if (record.turns.size > MAX_TURNS) record.copy(turns = record.turns.takeLast(MAX_TURNS)) else record

    private companion object {
        /** The service fits the session record to 6,000 characters, so older turns would be cut there. */
        const val MAX_TURNS = 20
    }
}
