package app.alamos.agent.domain.executor

import app.alamos.agent.domain.command.Plan

internal class MemoryPendingTransfers : PendingTransfers {
    private var transfer: PendingTransfer? = null

    override fun save(runId: String, plan: Plan) {
        transfer = PendingTransfer(runId, plan)
    }

    override fun clear(runId: String) {
        if (transfer?.runId == runId) transfer = null
    }

    override fun pending(installed: () -> Set<String>) = transfer
}
