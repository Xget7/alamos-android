package app.alamos.agent.domain.executor

import app.alamos.agent.domain.command.Plan

internal data class PendingTransfer(val runId: String, val plan: Plan)

internal interface PendingTransfers {
    fun save(runId: String, plan: Plan)
    fun clear(runId: String)
    fun pending(installed: () -> Set<String>): PendingTransfer?
}
