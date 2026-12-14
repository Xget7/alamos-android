package app.alamos.agent.domain.executor

internal object RunWire {
    private const val DONE = "done"
    private const val DONE_LATE = "done_late"
    private const val SKIPPED = "skipped"
    private const val RECONCILED = "reconciled"
    private const val STOPPED = "stopped"
    const val REJECTED = "rejected"

    fun reason(reason: FailureReason): String = reason.name.lowercase()

    fun result(result: StepResult): String = when (result) {
        StepResult.Done -> DONE
        StepResult.DoneLate -> DONE_LATE
        StepResult.Skipped -> SKIPPED
        StepResult.Reconciled -> RECONCILED
        StepResult.Stopped -> STOPPED
        is StepResult.Failed -> reason(result.reason)
    }

    fun errors(errors: List<String>): String = errors.joinToString(" ")

    fun answer(answer: Any?): Map<*, *> = answer as? Map<*, *> ?: emptyMap<String, Any?>()
}
