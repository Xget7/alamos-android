package app.alamos.agent.domain.executor

import app.alamos.agent.domain.command.Plan

internal fun interface PlanOpener {
    fun open(runId: String, plan: Plan, listener: OpenListener): AutoCloseable
}

internal interface OpenListener {
    val approvedEffects: Boolean get() = false

    fun onOpened(runner: PlanRunner)

    fun onFailed(reason: FailureReason)

    fun onBlocked(reason: FailureReason) {}

    fun onClosed()
}
