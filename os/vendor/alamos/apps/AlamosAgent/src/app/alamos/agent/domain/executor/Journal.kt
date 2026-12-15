package app.alamos.agent.domain.executor

import app.alamos.agent.domain.command.PackageName
import app.alamos.agent.domain.command.ScreenName
import app.alamos.agent.domain.command.Step
import app.alamos.agent.domain.command.ScrollDirection

internal data class JournalStep(
    val runId: String,
    val version: Int,
    val number: Int,
    val app: PackageName?,
    val screen: ScreenName? = null,
    val id: String? = null,
)

internal data class StepTiming(
    val elapsedMs: Long,
    val actMs: Long,
    val verifyMs: Long,
    val reads: Int,
    val readMs: Long,
    val imageReads: Int,
    val imageMs: Long,
    val startMs: Long = 0,
)

internal sealed interface JournalRecord {
    val step: JournalStep

    data class Before(
        override val step: JournalStep,
        val action: Step,
        val navigation: ScrollDirection? = null,
        val repair: Int? = null,
    ) : JournalRecord

    data class After(override val step: JournalStep, val result: StepResult, val timing: StepTiming) : JournalRecord

    data class NoAction(override val step: JournalStep, val result: StepResult, val timing: StepTiming) : JournalRecord


    data class LateAction(override val step: JournalStep) : JournalRecord

    data class Escalated(override val step: JournalStep, val escalation: Escalation) : JournalRecord
}

internal enum class JournalRowKind { BEFORE, AFTER, NO_ACTION, AUTH_BLOCKED, LATE_ACTION }

internal data class JournalRow(val step: Int, val kind: JournalRowKind, val result: StepResult? = null)

internal fun interface Journal {
    fun write(record: JournalRecord)

    fun observe(step: JournalStep, event: String, requestId: String? = null, nodes: Int? = null) {}

    fun dispatched(runId: String): Set<Int> = emptySet()

    fun rows(runId: String): List<JournalRow> = emptyList()
}
