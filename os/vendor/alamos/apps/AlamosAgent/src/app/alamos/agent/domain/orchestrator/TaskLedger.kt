package app.alamos.agent.domain.orchestrator

import app.alamos.agent.domain.command.Plan
import app.alamos.agent.domain.command.PlanWire
import app.alamos.agent.domain.executor.FailureReason
import app.alamos.agent.domain.json.JsonText
import app.alamos.agent.domain.json.StoredText
import java.util.UUID

/** What the entry point asks for when it sends a request. */
internal enum class TaskIntent {
    /** Start a task, even when another task is selected. */
    NEW,

    /**
     * A fresh voice turn. It answers the clarification that waits for the user,
     * otherwise it starts a task. It never continues a task that ended.
     */
    WAKE,

    /**
     * Continue the task that [UserRequest.taskId] names. Another selection makes
     * the request stale. Without a task ID it continues the selected task.
     */
    CONTINUE,

    /** Continue the named task and keep its interrupted run available. */
    RESUME,
}

/** The state of one request in the durable ledger. */
internal enum class TurnState {
    /** The request ID is written before the planning request is sent. */
    DISPATCHED,

    PLANNED,

    RUNNING,

    DONE,

    STOPPED,

    FAILED,
}

internal data class TurnRecord(
    val requestId: String,
    val text: String,
    val source: InputSource,
    val at: Long,
    val state: TurnState = TurnState.DISPATCHED,
    val runId: String? = null,
    val plan: Plan? = null,
    val reached: Int = 0,
    val failure: FailureReason? = null,
    val check: CheckResult? = null,
    val reply: String? = null,
    val presentation: TaskPresentation? = null,
    val readAt: Long? = null,
) {
    val run: PlannedRun? get() = plan?.let { PlannedRun(runId ?: requestId, it, presentation) }

    /** The request in the form that a resumed run sends again, on the task that holds the turn. */
    fun asRequest(taskId: String, intent: TaskIntent = TaskIntent.RESUME) = UserRequest(
        RequestId(source, requestId.substringAfter(':')), text, intent = intent, taskId = taskId,
    )
}

internal data class TaskRecord(
    val id: String,
    val source: InputSource,
    val createdAt: Long,
    val turns: List<TurnRecord>,
) {
    /** The turns before the last request, in the form that the session record reads. */
    fun earlier(): List<TaskTurn> = turns.dropLast(1).map { TaskTurn(it.text, it.run, it.check) }

    fun turn(requestId: String): TurnRecord? = turns.lastOrNull { it.requestId == requestId }

    fun ended(): Boolean = turns.lastOrNull()?.state in setOf(
        TurnState.DONE, TurnState.STOPPED, TurnState.FAILED,
    )

    /** The request in the form that a resumed run of [turn] sends again, on this task. */
    fun request(turn: TurnRecord, intent: TaskIntent = TaskIntent.RESUME) = turn.asRequest(id, intent)
}

/** The result of the feed asking the ledger to admit a request. */
internal sealed interface Admission {
    /** A turn exists for this request ID and it did not dispatch, so the request must not run again. */
    data class Replayed(val state: TurnState) : Admission

    /**
     * The request names a task that is no longer selected, so it must not reach
     * another task. A reply to an old task never changes the selected task.
     */
    data object Stale : Admission

    /**
     * The ledger did not write the request, so there is no durable duplicate
     * guard. The request must not be sent.
     */
    data object Unsaved : Admission

    /** The request can be sent. When it retries a dispatched turn, that turn is not repeated. */
    data class Accepted(val request: UserRequest) : Admission
}

/**
 * The durable identity of a task: the profile session ID, the selected task and its turns.
 * Every method is safe to call off the main thread.
 */
internal interface TaskLedger {
    fun sessionId(): String

    fun selected(): TaskRecord?

    fun find(taskId: String): TaskRecord?

    fun list(): List<TaskRecord>

    /** Writes the task and selects it. */
    fun save(task: TaskRecord)

    fun select(taskId: String?)

    fun remove(taskId: String)
}

/** A ledger in memory, for the host tests and for a build without a database. */
internal class MemoryTaskLedger(
    private val session: String = UUID.randomUUID().toString(),
) : TaskLedger {
    private val tasks = LinkedHashMap<String, TaskRecord>()
    private var selected: String? = null

    override fun sessionId(): String = session

    override fun selected(): TaskRecord? = selected?.let(tasks::get)

    override fun list(): List<TaskRecord> = tasks.values.reversed()

    override fun find(taskId: String): TaskRecord? = tasks[taskId]

    override fun save(task: TaskRecord) {
        tasks[task.id] = task
        selected = task.id
    }

    override fun select(taskId: String?) {
        selected = taskId?.takeIf(tasks::containsKey)
    }

    override fun remove(taskId: String) {
        tasks.remove(taskId)
        if (selected == taskId) selected = null
    }

    /** The number of tasks that the ledger holds. */
    val size: Int get() = tasks.size
}

/** The JSON form of the turns of a task in the durable ledger. */
internal object TaskFacts {
    private const val TURNS = "turns"
    private const val REQUEST_ID = "requestId"
    private const val TEXT = "text"
    private const val SOURCE = "source"
    private const val AT = "at"
    private const val READ_AT = "readAt"
    private const val RUN = "run"
    private const val PLAN = "plan"
    private const val REACHED = "reached"
    private const val FAILURE = "failure"
    private const val CHECK = "check"
    private const val STATE = "state"
    private const val KIND = "kind"
    private const val SUMMARY = "summary"
    private const val CONFIRMED = "confirmed"
    private const val NOT_CONFIRMED = "not_confirmed"
    private const val UNCHECKED = "unchecked"
    private const val LOCKED = "locked"
    private const val MAX_TEXT = 8_000
    private const val MAX_TURNS = 20

    fun write(turns: List<TurnRecord>): String = JsonText.write(mapOf(TURNS to turns.takeLast(MAX_TURNS).map(::writeTurn)))

    fun read(source: InputSource, createdAt: Long, facts: String): List<TurnRecord>? {
        val root = runCatching { JsonText.read(facts) }.getOrNull() as? Map<*, *> ?: return null
        val rawTurns = root[TURNS] as? List<*> ?: return null
        if (rawTurns.isEmpty()) return null
        return rawTurns.takeLast(MAX_TURNS).map { readTurn(it, source) ?: return null }
    }

    private fun readTurn(raw: Any?, taskSource: InputSource): TurnRecord? {
        val map = raw as? Map<*, *> ?: return null
        val requestId = map[REQUEST_ID] as? String ?: return null
        val text = (map[TEXT] as? String)?.let { StoredText.cut(it, MAX_TEXT) } ?: return null
        if (requestId.isEmpty() || requestId.length > MAX_TEXT || text.isEmpty()) return null
        val turnSource = InputSource.entries.firstOrNull { it.name == map[SOURCE] } ?: taskSource
        val plan = when (val rawPlan = map[PLAN]) {
            null -> null
            else -> PlanWire.read(rawPlan) ?: return null
        }
        return TurnRecord(
            requestId = requestId,
            text = text,
            source = turnSource,
            at = (map[AT] as? Number)?.toLong() ?: 0L,
            state = TurnState.entries.firstOrNull { it.name == map[STATE] } ?: TurnState.DISPATCHED,
            runId = (map[RUN] as? String)?.takeIf { it.isNotEmpty() },
            plan = plan,
            reached = ((map[REACHED] as? Number)?.toInt() ?: 0).coerceAtLeast(0),
            failure = FailureReason.entries.firstOrNull { it.name == map[FAILURE] },
            check = readCheck(map[CHECK]),
            reply = (map[ServiceField.MESSAGE] as? String)?.takeIf(String::isNotBlank)?.let { StoredText.cut(it, MAX_TEXT) },
            presentation = TaskPresentation.read(map[ServiceField.PRESENTATION]),
            readAt = (map[READ_AT] as? Number)?.toLong()?.takeIf { it > 0 },
        )
    }

    private fun writeTurn(turn: TurnRecord): Map<String, Any?> = buildMap {
        put(REQUEST_ID, turn.requestId)
        put(TEXT, StoredText.cut(turn.text, MAX_TEXT))
        put(SOURCE, turn.source.name)
        put(AT, turn.at)
        put(STATE, turn.state.name)
        turn.runId?.let { put(RUN, it) }
        turn.plan?.let { put(PLAN, PlanWire.storable(it)) }
        if (turn.reached != 0) put(REACHED, turn.reached)
        turn.failure?.let { put(FAILURE, it.name) }
        turn.check?.let { put(CHECK, writeCheck(it)) }
        turn.reply?.let { put(ServiceField.MESSAGE, StoredText.cut(it, MAX_TEXT)) }
        turn.presentation?.let { put(ServiceField.PRESENTATION, it.toWire()) }
        turn.readAt?.let { put(READ_AT, it) }
    }

    private fun readCheck(raw: Any?): CheckResult? {
        val map = raw as? Map<*, *> ?: return null
        val summary = (map[SUMMARY] as? String).orEmpty()
        return when (map[KIND]) {
            CONFIRMED -> CheckResult.Confirmed(summary)
            NOT_CONFIRMED -> CheckResult.NotConfirmed(summary)
            UNCHECKED -> CheckResult.Unchecked(summary)
            LOCKED -> CheckResult.Locked
            else -> null
        }
    }

    private fun writeCheck(result: CheckResult): Map<String, Any?> = when (result) {
        is CheckResult.Confirmed -> mapOf(KIND to CONFIRMED, SUMMARY to result.summary)
        is CheckResult.NotConfirmed -> mapOf(KIND to NOT_CONFIRMED, SUMMARY to result.summary)
        is CheckResult.Unchecked -> mapOf(KIND to UNCHECKED, SUMMARY to result.cause)
        CheckResult.Locked -> mapOf(KIND to LOCKED)
    }

}
