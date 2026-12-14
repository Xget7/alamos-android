package app.alamos.agent.domain.orchestrator

import app.alamos.agent.domain.command.Plan
import app.alamos.agent.domain.command.Screen
import app.alamos.agent.domain.executor.RunOutcome
import app.alamos.agent.domain.planner.read.Planning

internal sealed interface CheckResult {
    data class Confirmed(val summary: String) : CheckResult

    data class NotConfirmed(val summary: String) : CheckResult

    data class Unchecked(val cause: String) : CheckResult

    data object Locked : CheckResult
}

internal fun interface ResultCheck {
    fun check(request: UserRequest, plan: Plan, outcome: RunOutcome, screen: Screen?, done: (CheckResult) -> Unit): Planning
}
