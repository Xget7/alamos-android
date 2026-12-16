package app.alamos.agent.domain.executor

import app.alamos.agent.domain.command.Screen
import app.alamos.agent.domain.command.Step
import app.alamos.agent.domain.function.FunctionOutcome

internal enum class FailureReason {
    NOT_FOUND,
    SEVERAL_FOUND,
    ACTION_FAILED,
    READ_FAILED,
    TIMEOUT,
    APP_LOST,
    NEEDS_CONFIRMATION,
    REFUSED,
    RUNNER_FAILED,
    NOT_ALLOWED,
    DEVICE_LOCKED,
    NO_SESSION,
    SCREEN_LIMIT,
    SESSION_CLOSED,
    EFFECT_UNKNOWN,
    DELEGATED,
    SIGN_IN_NEEDED,
    SYSTEM_REQUEST;

    /** The app still works after this failure. Only the step did not find its way, so a repair or a check can follow. */
    val leavesApp: Boolean
        get() = when (this) {
            NOT_FOUND, SEVERAL_FOUND, ACTION_FAILED, TIMEOUT, DELEGATED -> true
            else -> false
        }
}

internal sealed interface StepResult {
    data object Done : StepResult

    data object DoneLate : StepResult

    data object Skipped : StepResult

    data object Reconciled : StepResult

    data object Stopped : StepResult

    data class Failed(val reason: FailureReason) : StepResult
}

internal sealed interface RunOutcome {
    data object Done : RunOutcome

    data object Stopped : RunOutcome

    data class Failed(val index: Int, val reason: FailureReason, val escalation: Escalation? = null) : RunOutcome
}

internal data class MatchCount(val rows: Int, val matched: Int) {
    val pending get() = rows - matched
}

internal sealed interface RunEvent {
    data class StepStarted(val index: Int, val total: Int, val step: Step) : RunEvent

    data class ScreenAction(val index: Int, val choice: String?) : RunEvent

    data class StepSkipped(val index: Int) : RunEvent

    data class StepDone(val index: Int) : RunEvent

    data class Matched(val count: MatchCount) : RunEvent

    data class Called(val index: Int, val outcome: FunctionOutcome) : RunEvent

    /** The user has the app. [screen] is the last one that the run read before that, because the app has no hidden screen now. */
    data class Shown(val index: Int, val screen: Screen? = null) : RunEvent

    data class Previewed(val index: Int, val preview: Preview) : RunEvent

    data class Ended(val outcome: RunOutcome) : RunEvent
}

internal fun interface RunListener {
    fun onEvent(event: RunEvent)

    fun onStepFrame(frame: StepFrame) = Unit
}

internal interface PlanRun {
    fun stop()

    fun fail(reason: FailureReason)

    fun pause(ready: (Boolean) -> Unit)
}
