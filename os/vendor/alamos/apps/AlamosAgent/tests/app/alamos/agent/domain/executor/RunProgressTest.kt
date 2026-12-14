package app.alamos.agent.domain.executor

import app.alamos.agent.domain.command.PackageName
import app.alamos.agent.domain.command.Step
import kotlin.test.Test
import kotlin.test.assertEquals

class RunProgressTest {
    @Test
    fun `screen decisions belong to the active step until that step ends`() {
        val active = RunProgress.START.after(RunEvent.ScreenAction(1, null))
        kotlin.test.assertTrue(active.screenActions.containsKey(1))
        val chosen = active.after(RunEvent.ScreenAction(1, ReadNavigation.FORWARD))
        kotlin.test.assertEquals(ReadNavigation.FORWARD, chosen.screenActions[1])
        kotlin.test.assertTrue(chosen.after(RunEvent.StepDone(1)).screenActions.isEmpty())
        kotlin.test.assertTrue(chosen.after(RunEvent.Ended(RunOutcome.Stopped)).screenActions.isEmpty())
    }

    private val step = Step.Open(PackageName("com.android.settings"))

    private fun fold(vararg events: RunEvent) = events.fold(RunProgress.START, RunProgress::after)

    @Test
    fun `old steps keep their outcome when the preview byte budget fills`() {
        val image = ByteArray(64 * 1024)
        val progress = (1..65).fold(RunProgress.START) { state, number ->
            state.withFrame(StepFrame("run", number, 0, StepResult.Done, image))
        }
        assertEquals((1..65).toList(), progress.stepFrames.map { it.number })
        assertEquals(null, progress.stepFrames.first().jpeg)
        assertEquals(64, progress.stepFrames.count { it.jpeg != null })
    }

    @Test
    fun `a started step is the current one and a finished step moves past it`() {
        assertEquals(RunProgress(reached = 1, outcome = null, active = setOf(1)), fold(RunEvent.StepStarted(1, 3, step)))
        assertEquals(RunProgress(reached = 2, outcome = null), fold(RunEvent.StepStarted(1, 3, step), RunEvent.StepDone(1)))
        assertEquals(RunProgress(reached = 1, outcome = null), fold(RunEvent.StepStarted(0, 3, step), RunEvent.StepSkipped(0)))
    }

    @Test
    fun `the first of the running steps is the current one until each of them ends`() {
        val both = fold(RunEvent.StepStarted(2, 5, step), RunEvent.StepStarted(1, 5, step))
        assertEquals(RunProgress(reached = 1, outcome = null, active = setOf(1, 2)), both)
        assertEquals(RunProgress(reached = 2, outcome = null, active = setOf(2)), both.after(RunEvent.StepDone(1)))
        assertEquals(RunProgress(reached = 1, outcome = null, active = setOf(1)), both.after(RunEvent.StepSkipped(2)))
        assertEquals(RunProgress(reached = 3, outcome = null), both.after(RunEvent.StepDone(1)).after(RunEvent.StepDone(2)))
        assertEquals(emptySet(), both.after(RunEvent.Ended(RunOutcome.Stopped)).active)
    }

    @Test
    fun `the end keeps the failed step current and a full run reaches the end`() {
        val failed = RunOutcome.Failed(1, FailureReason.TIMEOUT)
        assertEquals(RunProgress(reached = 1, outcome = failed), fold(RunEvent.StepStarted(1, 3, step), RunEvent.Ended(failed)))
        assertEquals(
            RunProgress(reached = 3, outcome = RunOutcome.Done),
            fold(RunEvent.StepStarted(2, 3, step), RunEvent.StepDone(2), RunEvent.Ended(RunOutcome.Done)),
        )
        assertEquals(
            RunProgress(reached = 2, outcome = RunOutcome.Stopped),
            fold(RunEvent.StepStarted(2, 3, step), RunEvent.Ended(RunOutcome.Stopped)),
        )
    }
}
