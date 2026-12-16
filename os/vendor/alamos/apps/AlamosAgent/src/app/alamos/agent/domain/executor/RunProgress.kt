package app.alamos.agent.domain.executor

import app.alamos.agent.domain.command.Plan
import app.alamos.agent.domain.command.Screen
import app.alamos.agent.domain.command.Step
import app.alamos.agent.domain.command.StepClass
import app.alamos.agent.domain.function.FunctionOutcome

internal data class StepFrame(
    val runId: String,
    val number: Int,
    val index: Int,
    val result: StepResult,
    val jpeg: ByteArray?,
    val target: ByteArray? = null,
    /** The step selected a control. The picture of that control can go to keep the size limit, and its place stays. */
    val selected: Boolean = target != null,
)

internal data class RunProgress(
    val reached: Int,
    val outcome: RunOutcome?,
    val finalScreen: Screen? = null,
    val matches: MatchCount? = null,
    val stepFrames: List<StepFrame> = emptyList(),
    val active: Set<Int> = emptySet(),
    val screenActions: Map<Int, String?> = emptyMap(),
    val calls: Map<Int, FunctionOutcome> = emptyMap(),
    val observations: String? = null,
    val shown: Boolean = false,
    val preview: Preview? = null,
) {
    fun after(event: RunEvent): RunProgress = when (event) {
        is RunEvent.StepStarted -> (active + event.index).let { copy(reached = it.min(), active = it) }
        is RunEvent.StepSkipped -> ended(event.index)
        is RunEvent.StepDone -> ended(event.index)
        is RunEvent.ScreenAction -> copy(screenActions = screenActions + (event.index to event.choice))
        is RunEvent.Matched -> copy(matches = event.count)
        is RunEvent.Called -> copy(calls = calls + (event.index to event.outcome))
        is RunEvent.Shown -> copy(shown = true, finalScreen = event.screen)
        is RunEvent.Previewed -> copy(preview = event.preview)
        is RunEvent.Ended -> copy(outcome = event.outcome, active = emptySet(), screenActions = emptyMap())
    }

    /**
     * True when the run failed at its last work and the screen can show the result all the same.
     * The planner names the goal of a step before it sees the app, so a wrong name fails a step that did its work.
     * A run that left work to do, that can have a step with no undo, or that repeats its steps did not get its result.
     */
    fun mayShowResult(plan: Plan): Boolean {
        val failed = outcome as? RunOutcome.Failed ?: return false
        val step = plan.steps.getOrNull(failed.index) ?: return false
        return failed.reason.leavesApp && finalScreen != null && reached == failed.index && step != Step.Show &&
            plan.steps.drop(failed.index + 1).all { it == Step.Show } &&
            plan.steps.none { it == Step.EachMatch || it.stepClass == StepClass.IRREVERSIBLE } && plan.browse == null
    }

    /** The failed run after a check found its result on the screen. [given] is false when the user did not get the app. */
    fun confirmed(plan: Plan, given: Boolean): RunProgress {
        if (!given) return copy(reached = plan.steps.lastIndex, outcome = RunOutcome.Failed(plan.steps.lastIndex, FailureReason.ACTION_FAILED))
        val frames = stepFrames.map { if (it.result is StepResult.Failed) it.copy(result = StepResult.DoneLate) else it }
        return copy(reached = plan.steps.size, outcome = RunOutcome.Done, shown = plan.endsOnMainScreen, stepFrames = frames)
    }

    private fun ended(index: Int): RunProgress {
        val left = active - index
        return copy(reached = left.minOrNull() ?: (index + 1), active = left, screenActions = screenActions - index)
    }

    fun withFrame(frame: StepFrame): RunProgress {
        val frames = stepFrames + frame
        var bytes = 0
        val bounded = frames.asReversed().map { step ->
            fun keep(image: ByteArray?): ByteArray? {
                if (image == null || bytes + image.size > MAX_FRAME_BYTES) return null
                bytes += image.size
                return image
            }
            step.copy(jpeg = keep(step.jpeg), target = keep(step.target))
        }.asReversed()
        return copy(stepFrames = bounded)
    }

    companion object {
        private const val MAX_FRAME_BYTES = 4 * 1024 * 1024
        val START = RunProgress(reached = 0, outcome = null)
    }
}
