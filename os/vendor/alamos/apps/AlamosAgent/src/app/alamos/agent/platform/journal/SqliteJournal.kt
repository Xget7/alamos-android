package app.alamos.agent.platform.journal

import android.content.ContentValues
import app.alamos.agent.domain.command.Key
import app.alamos.agent.domain.command.PlanWire
import app.alamos.agent.domain.command.Step
import app.alamos.agent.domain.executor.Escalation
import app.alamos.agent.domain.executor.FailureReason
import app.alamos.agent.domain.executor.Journal
import app.alamos.agent.domain.executor.JournalRecord
import app.alamos.agent.domain.executor.JournalRow
import app.alamos.agent.domain.executor.JournalRowKind
import app.alamos.agent.domain.executor.JournalStep
import app.alamos.agent.domain.executor.StepResult
import app.alamos.agent.domain.executor.StepTiming
import app.alamos.agent.domain.json.JsonText
import org.json.JSONObject

internal class SqliteJournal(private val database: JournalDatabase) : Journal {
    private val kinds = mapOf(
        JournalSchema.BEFORE to JournalRowKind.BEFORE,
        JournalSchema.AFTER to JournalRowKind.AFTER,
        JournalSchema.NO_ACTION to JournalRowKind.NO_ACTION,
        JournalSchema.AUTH_BLOCKED to JournalRowKind.AUTH_BLOCKED,
        JournalSchema.LATE_ACTION to JournalRowKind.LATE_ACTION,
    )

    override fun write(record: JournalRecord) {
        val values = ContentValues().apply {
            put(JournalSchema.AT, System.currentTimeMillis())
            put(JournalSchema.RUN, record.step.runId)
            put(JournalSchema.VERSION, record.step.version)
            put(JournalSchema.STEP, record.step.number)
            put(JournalSchema.APP, record.step.app?.name)
            when (record) {
                is JournalRecord.Before -> {
                    put(JournalSchema.KIND, JournalSchema.BEFORE)
                    put(JournalSchema.DETAIL, record.navigation?.let { JsonText.write(mapOf(Key.DO to "scroll", Key.DIRECTION to it.wire)) } ?: detail(record.action, record.repair))
                }
                is JournalRecord.After -> {
                    put(JournalSchema.KIND, JournalSchema.AFTER)
                    put(JournalSchema.DETAIL, detail(record.result))
                    put(JournalSchema.TIMING, timing(record.step, record.timing))
                }
                is JournalRecord.NoAction -> {
                    put(JournalSchema.KIND, JournalSchema.NO_ACTION)
                    put(JournalSchema.DETAIL, detail(record.result))
                    put(JournalSchema.TIMING, timing(record.step, record.timing))
                }
                is JournalRecord.LateAction -> {
                    put(JournalSchema.KIND, JournalSchema.LATE_ACTION)
                    put(JournalSchema.DETAIL, JournalSchema.DONE)
                }
                is JournalRecord.Escalated -> {
                    put(JournalSchema.KIND, JournalSchema.ESCALATED)
                    put(JournalSchema.DETAIL, detail(record.escalation))
                }
            }
        }
        database.insert(JournalSchema.TABLE, values)
    }

    override fun observe(step: JournalStep, event: String, requestId: String?, nodes: Int?) {
        val detail = JSONObject().put("event", event).putOpt("requestId", requestId).putOpt("nodes", nodes)
        database.insert(JournalSchema.TABLE, ContentValues().apply {
            put(JournalSchema.AT, System.currentTimeMillis())
            put(JournalSchema.RUN, step.runId)
            put(JournalSchema.VERSION, step.version)
            put(JournalSchema.STEP, step.number)
            put(JournalSchema.APP, step.app?.name)
            put(JournalSchema.KIND, "observation")
            put(JournalSchema.DETAIL, detail.toString())
        })
    }

    override fun dispatched(runId: String): Set<Int> = database.access { db ->
        db.query(JournalSchema.TABLE, arrayOf(JournalSchema.STEP), "${JournalSchema.RUN} = ? AND ${JournalSchema.KIND} = ?",
            arrayOf(runId, JournalSchema.BEFORE), null, null, null).use { rows ->
            buildSet { while (rows.moveToNext()) add(rows.getInt(0)) }
        }
    }

    override fun rows(runId: String): List<JournalRow> = database.access { db ->
        db.query(JournalSchema.TABLE, arrayOf(JournalSchema.STEP, JournalSchema.KIND, JournalSchema.DETAIL),
            "${JournalSchema.RUN} = ?", arrayOf(runId), null, null, JournalSchema.ID).use { rows ->
            buildList {
                while (rows.moveToNext()) {
                    val kind = kinds[rows.getString(1)] ?: continue
                    val hasResult = kind == JournalRowKind.AFTER || kind == JournalRowKind.NO_ACTION
                    add(JournalRow(rows.getInt(0), kind, if (hasResult) result(rows.getString(2)) else null))
                }
            }
        }
    }

    private fun result(detail: String): StepResult = when (detail) {
        JournalSchema.DONE -> StepResult.Done
        JournalSchema.DONE_LATE -> StepResult.DoneLate
        JournalSchema.SKIPPED -> StepResult.Skipped
        JournalSchema.RECONCILED -> StepResult.Reconciled
        JournalSchema.STOPPED -> StepResult.Stopped
        else -> StepResult.Failed(FailureReason.entries.firstOrNull { it.name == detail } ?: FailureReason.EFFECT_UNKNOWN)
    }

    private fun timing(step: JournalStep, timing: StepTiming) = JSONObject()
        .put(TimingFields.STEP_MS, timing.elapsedMs)
        .put(TimingFields.ACT_MS, timing.actMs)
        .put(TimingFields.VERIFY_MS, timing.verifyMs)
        .put(TimingFields.READS, timing.reads)
        .put(TimingFields.READ_MS, timing.readMs)
        .put(TimingFields.IMAGE_READS, timing.imageReads)
        .put(TimingFields.IMAGE_MS, timing.imageMs)
        .put(TimingFields.START_MS, timing.startMs)
        .putOpt(TimingFields.SCREEN, step.screen?.name)
        .putOpt(TimingFields.NODE, step.id)
        .toString()

    private fun detail(step: Step, repair: Int?) =
        JsonText.write(PlanWire.step(step) - Key.TEXT + listOfNotNull(repair?.let { JournalSchema.REPAIR to it }))

    private fun detail(escalation: Escalation) = JSONObject()
        .put(JournalSchema.ESCALATION_KIND, escalation.kind.wire)
        .putOpt(JournalSchema.CAUSE, escalation.cause?.wire)
        .put(JournalSchema.TRIED, escalation.tried.size)
        .toString()

    private fun detail(result: StepResult) = when (result) {
        StepResult.Done -> JournalSchema.DONE
        StepResult.DoneLate -> JournalSchema.DONE_LATE
        StepResult.Skipped -> JournalSchema.SKIPPED
        StepResult.Reconciled -> JournalSchema.RECONCILED
        StepResult.Stopped -> JournalSchema.STOPPED
        is StepResult.Failed -> result.reason.name
    }
}

private object TimingFields {
    const val STEP_MS = "step_ms"
    const val ACT_MS = "act_ms"
    const val VERIFY_MS = "verify_ms"
    const val READS = "reads"
    const val READ_MS = "read_ms"
    const val IMAGE_READS = "image_reads"
    const val IMAGE_MS = "image_ms"
    const val START_MS = "start_ms"
    const val SCREEN = "screen"
    const val NODE = "node"
}

private object JournalSchema {
    const val TABLE = "steps"
    const val ID = "id"
    const val AT = "at"
    const val RUN = "run"
    const val VERSION = "version"
    const val STEP = "step"
    const val APP = "app"
    const val KIND = "kind"
    const val DETAIL = "detail"
    const val REPAIR = "repair"
    const val TIMING = "timing"
    const val BEFORE = "before"
    const val AFTER = "after"
    const val NO_ACTION = "no_action"
    const val LATE_ACTION = "late_action"
    const val ESCALATED = "escalated"
    const val ESCALATION_KIND = "kind"
    const val CAUSE = "cause"
    const val TRIED = "tried"
    const val AUTH_BLOCKED = "BLOCKED_ON_USER_AUTH"
    const val DONE = "DONE"
    const val DONE_LATE = "DONE_LATE"
    const val SKIPPED = "SKIPPED"
    const val RECONCILED = "RECONCILED"
    const val STOPPED = "STOPPED"
}
