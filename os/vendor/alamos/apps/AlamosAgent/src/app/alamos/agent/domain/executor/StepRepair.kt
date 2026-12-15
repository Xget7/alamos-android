package app.alamos.agent.domain.executor

import app.alamos.agent.domain.command.Cause
import app.alamos.agent.domain.command.Step

internal fun interface StepRepair {
    fun repair(request: StepRepairRequest, done: (Any?) -> Unit): DecisionCall

    fun supportsSupervision(): Boolean = false

    companion object {
        const val ACTIVITY = "repair"
        const val SUPERVISION = "supervision"
        const val REACH_ACTIVITY = "reach"
        const val PREVIEW_ACTIVITY = "preview"
        const val PER_STEP = 5
        const val REACH_PER_STEP = 10
        const val PER_RUN = 20
    }
}

internal data class StepRepairRequest(
    val requestId: String,
    val lane: String,
    val goal: String,
    val task: String?,
    val step: Step,
    val purpose: String?,
    val cause: FailureReason,
    val screen: String,
    val tried: List<RepairTry>,
    val supervise: Boolean = false,
    val screenshotJpeg: String? = null,
    val notification: String? = null,
)

internal sealed interface RepairTry {
    data class Ran(val step: Step, val result: StepResult) : RepairTry

    data class Rejected(val answer: Any?, val errors: List<String>) : RepairTry
}

internal enum class EscalationKind(val wire: String) {
    ESCALATED("escalated"),
    FAILED("failed"),
    NO_BUDGET("no_budget"),
    UNAVAILABLE("unavailable"),
}

internal data class Escalation(val kind: EscalationKind, val cause: Cause?, val tried: List<RepairTry>)
