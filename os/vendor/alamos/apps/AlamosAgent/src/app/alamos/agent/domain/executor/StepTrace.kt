package app.alamos.agent.domain.executor

import app.alamos.agent.domain.function.FunctionOutcome

internal object TraceText {
    const val NONE = "-"
    const val START = "start"
    const val INTERRUPTED = "interrupted"
    const val STEP = "step"
    const val DEPENDENCY_WAIT = "dependency_wait"
    const val LANE = "lane"
    const val SESSION_OPEN = "session_open"
    const val SESSION = "session"
    const val JOIN = "join"
    const val IMAGE_WAIT = "image_wait"
    const val TREE_READ = "tree_read"
    const val RETRY_WAIT = "retry_wait"
    const val VERIFY_SHOWN = "verify_shown"
    const val IMAGE_READ = "image_read"
    const val IMAGE_VERIFY = "image_verify"
    const val JOURNAL_BEFORE = "journal_before"
    const val JOURNAL_RESULT = "journal_result"
    const val DISPATCH = "dispatch"
    const val RETURNED = "returned"
    const val FUNCTION_FAILED = "function_failed_"
    const val POSTCONDITION = "postcondition"
    const val THUMBNAIL = "thumbnail"
    const val READY = "ready"
    const val OPENED = "opened"
    const val CLOSED = "closed"
    const val MATCHED = "matched"
    const val EMPTY = "empty"
    const val OBSERVED = "observed"
    const val UNAVAILABLE = "unavailable"
    const val CAPTURED = "captured"
    const val WRITTEN = "written"
    const val FIRED = "fired"
    const val EXHAUSTED = "exhausted"
    const val CANCELLED = "cancelled"
    const val DONE = "done"
    const val DONE_LATE = "done_late"
    const val SKIPPED = "skipped"
    const val RECONCILED = "reconciled"
    const val STOPPED = "stopped"

    fun provider(provider: ImageProvider) = " provider=${provider.name.lowercase()}"

    fun releasedBy(number: Int?) = " released_by=${number ?: NONE}"

    fun display(id: Int) = " display=$id"

    fun failed(code: Int) = "failed_$code"

    fun joined(rows: Int, images: Int, pairs: Int) = " rows=$rows images=$images pairs=$pairs"

    fun function(outcome: FunctionOutcome) = when (outcome) {
        is FunctionOutcome.Returned -> RETURNED
        is FunctionOutcome.Failed -> FUNCTION_FAILED + outcome.code
        FunctionOutcome.Unavailable -> UNAVAILABLE
    }

    fun outcome(result: StepResult) = when (result) {
        StepResult.Done -> DONE
        StepResult.DoneLate -> DONE_LATE
        StepResult.Skipped -> SKIPPED
        StepResult.Reconciled -> RECONCILED
        StepResult.Stopped -> STOPPED
        is StepResult.Failed -> result.reason.name
    }
}

/** All calls run on the plan's serial executor. Only operation metadata goes to the sink. */
internal class StepTrace(
    private val step: JournalStep,
    private val verb: String,
    private val now: () -> Long,
    private val write: (String) -> Unit,
) {
    private data class Attempt(val operation: String, val started: Long, val detail: String)
    private var sequence = 0
    private val pending = mutableMapOf<Int, Attempt>()

    fun start(operation: String, detail: String = "", at: Long = now()): Int {
        val id = ++sequence
        pending[id] = Attempt(operation, at, detail)
        emit(id, operation, at, TraceText.START, 0, detail)
        return id
    }

    fun finish(id: Int?, outcome: String, detail: String = "") {
        if (id == null) return
        val attempt = pending.remove(id) ?: return
        val at = now()
        emit(id, attempt.operation, at, outcome, at - attempt.started, attempt.detail + detail)
    }

    fun close() {
        for (id in pending.keys.toList()) finish(id, TraceText.INTERRUPTED)
    }

    private fun emit(id: Int, operation: String, at: Long, outcome: String, nanos: Long, detail: String) {
        write("run=${step.runId} step=${step.number} app=${step.app?.name ?: TraceText.NONE} verb=$verb " +
            "op=$operation attempt=$id at_ns=$at outcome=$outcome duration_us=${nanos / 1000} " +
            "screen=${step.screen?.name ?: TraceText.NONE} node=${step.id ?: TraceText.NONE}$detail")
    }
}
