package app.alamos.agent.domain.executor

import app.alamos.agent.domain.command.Screen
import app.alamos.agent.domain.function.FunctionOutcome

internal data class StepFrame(
    val runId: String,
    val number: Int,
    val index: Int,
    val result: StepResult,
    val jpeg: ByteArray?,
    val target: ByteArray? = null,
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
        is RunEvent.Shown -> copy(shown = true)
        is RunEvent.Previewed -> copy(preview = event.preview)
        is RunEvent.Ended -> copy(outcome = event.outcome, active = emptySet(), screenActions = emptyMap())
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
