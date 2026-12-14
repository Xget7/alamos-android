package app.alamos.agent.platform.journal

import android.content.ContentValues
import app.alamos.agent.domain.command.Plan
import app.alamos.agent.domain.command.PlanCheck
import app.alamos.agent.domain.command.PlanCheckResult
import app.alamos.agent.domain.command.PlanWire
import app.alamos.agent.domain.executor.PendingTransfer
import app.alamos.agent.domain.executor.PendingTransfers
import app.alamos.agent.domain.json.JsonText

internal class SqlitePendingTransfers(private val database: JournalDatabase) : PendingTransfers {
    override fun save(runId: String, plan: Plan) {
        require(plan.canResume)
        val values = ContentValues().apply {
            put("slot", 1)
            put("run", runId)
            put("detail", JsonText.write(PlanWire.toWire(plan)))
        }
        database.access { it.replaceOrThrow("recovery", null, values) }
    }

    override fun clear(runId: String) {
        database.access { it.delete("recovery", "run = ?", arrayOf(runId)) }
    }

    override fun pending(installed: () -> Set<String>): PendingTransfer? {
        val (runId, encodedPlan) = database.access { db ->
            db.rawQuery("SELECT run, detail FROM recovery WHERE slot = 1", null).use { row ->
                if (row.moveToFirst()) row.getString(0) to row.getString(1) else null
            }
        } ?: return null
        val wire = runCatching { JsonText.read(encodedPlan) }.getOrNull()
        val result = PlanCheck(installed, ordersOrPays = { true }).check(wire) as? PlanCheckResult.Valid ?: return null
        val plan = result.plan.takeIf { it.canResume } ?: return null
        return PendingTransfer(runId, plan)
    }
}
