package app.alamos.task

import app.alamos.ui.tokens.AssistantColors
import app.alamos.ui.tokens.contrast
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskStateTest {
    private val ask = Message(fromUser = true, text = "Get me a ride")
    private val answer = Message(fromUser = false, text = "Which app?")

    @Test
    fun `prompt answer and input text each have a contrast of at least 4 point 5`() {
        val colors = AssistantColors
        for (tone in listOf(colors.prompt, colors.answer, colors.quiet, colors.primary)) {
            assertTrue(contrast(tone.fill, tone.on) >= 4.5)
        }
        assertTrue(contrast(colors.SECONDARY, colors.GRAPHITE) >= 4.5)
    }

    @Test
    fun `a status dot is white or grey and never a colour`() {
        val neutral = setOf(AssistantColors.INK, AssistantColors.SECONDARY)
        for (status in TaskStatus.values()) assertTrue("$status", status.dot in neutral)
        assertEquals(AssistantColors.INK, TaskStatus.RUNNING.dot)
        assertEquals(AssistantColors.INK, TaskStatus.DONE.dot)
    }

    @Test
    fun `the user can stop a task that runs and an answer that Alamos still writes`() {
        val done = TaskState("Send", TaskStatus.DONE, listOf(ask), "", steps = listOf(Step("Messages", "Send")))
        assertTrue(done.copy(status = TaskStatus.RUNNING).stops)
        assertTrue(done.copy(answering = true).stops)
        assertFalse(done.stops)
    }

    @Test
    fun `only a proposed task waits for the user, before its first step`() {
        assertEquals(
            listOf(TaskStatus.PROPOSED, TaskStatus.RUNNING, TaskStatus.DONE, TaskStatus.INCOMPLETE, TaskStatus.STOPPED, TaskStatus.INTERRUPTED),
            TaskStatus.values().toList(),
        )
        val proposed = TaskState("Send", TaskStatus.PROPOSED, listOf(ask), "Accept to start the task.", steps = listOf(Step("Messages", "Send")))
        assertFalse(proposed.status.open)
        assertTrue(proposed.headsScreen)
        assertEquals(null, replyOf(proposed))
        assertEquals(null, countOf(proposed))
        assertEquals(AssistantColors.SECONDARY, TaskStatus.PROPOSED.dot)
    }

    @Test
    fun `a proposed task shows what cannot be undone and its choices on the task card`() {
        val choices = listOf(Action("accept", "Accept", primary = true), Action("decline", "Decline"))
        val proposed = TaskState(
            "Send", TaskStatus.PROPOSED, listOf(ask), "Alamos cannot undo this: Tap Send.",
            steps = listOf(Step("Messages", "Send")), actions = choices,
        )
        assertEquals("Alamos cannot undo this: Tap Send.", proposed.cardNote)
        assertEquals(choices, proposed.cardActions)
        assertNull(proposed.copy(status = TaskStatus.RUNNING).cardNote)
    }

    @Test
    fun `a ride keeps its choices on its result card`() {
        val ride = TaskState(
            "Ride", TaskStatus.DONE, listOf(ask), "",
            actions = listOf(Action("book", "Book", primary = true)),
            result = RideResult("Uber", "", "$", "10", Place("Home", ""), Place("Work", "")),
        )
        assertEquals(emptyList<Action>(), ride.cardActions)
    }

    @Test
    fun `the dot of a task that did not finish is white`() {
        assertEquals(AssistantColors.INK, TaskStatus.INCOMPLETE.dot)
    }

    @Test
    fun `the task card heads the screen while a task works on a screen`() {
        val running = TaskState("Timer", TaskStatus.RUNNING, listOf(ask), "Use a function of Clock")
        assertTrue(running.headsScreen)
        assertFalse(running.copy(worksOnScreen = false).headsScreen)
        assertTrue(running.copy(worksOnScreen = false, thread = emptyList()).headsScreen)
        assertFalse(running.copy(status = TaskStatus.DONE).headsScreen)
        assertFalse(running.copy(showTaskCard = false).headsScreen)
    }

    @Test
    fun `the dot of a status shows on its chip`() {
        for (status in TaskStatus.values()) {
            val ratio = contrast(status.dot, AssistantColors.CANVAS)
            assertTrue("$status dot is $ratio:1", ratio >= 4.5)
        }
    }

    @Test
    fun `the final reply preserves the result or failure and avoids repeated guidance`() {
        val done = TaskState("Receipts", TaskStatus.DONE, listOf(ask), "", result = SummaryResult("4 of 5 matched"))
        assertEquals("4 of 5 matched", replyOf(done))
        assertNull(replyOf(done.copy(status = TaskStatus.RUNNING)))
        val failed = done.copy(status = TaskStatus.INCOMPLETE, result = null, step = "Could not read Photos")
        assertEquals(failed.step, replyOf(failed))
        assertNull(replyOf(failed.copy(thread = listOf(ask, Message(false, failed.step)))))
    }

    @Test
    fun `only a task that works can be stopped`() {
        assertEquals(listOf(TaskStatus.RUNNING), TaskStatus.values().filter { it.open })
    }

    @Test
    fun `the steps before the reached one are done and the steps after it wait`() {
        assertEquals(
            listOf(StepMark.DONE, StepMark.DONE, StepMark.CURRENT, StepMark.WAITING),
            (0..3).map { markOf(it, reached = 2, TaskStatus.RUNNING) },
        )
    }

    @Test
    fun `a finished task has no current step`() {
        assertEquals(listOf(StepMark.DONE, StepMark.DONE), (0..1).map { markOf(it, reached = 2, TaskStatus.DONE) })
    }

    @Test
    fun `a task that is not complete shows which step is not confirmed`() {
        assertEquals(
            listOf(StepMark.DONE, StepMark.FAILED, StepMark.WAITING),
            (0..2).map { markOf(it, reached = 1, TaskStatus.INCOMPLETE) },
        )
        assertEquals(StepMark.ENDED, markOf(1, 1, TaskStatus.STOPPED))
        assertEquals(StepMark.ENDED, markOf(1, 1, TaskStatus.INTERRUPTED))
    }

    @Test
    fun `the counter gives the number of the step on the step row and the number of steps`() {
        val plan = (1..5).map { Step("Settings", "Step $it") }
        val running = TaskState("Data Saver", TaskStatus.RUNNING, listOf(ask), "Step 2", plan, reached = 1)
        assertEquals(StepCount(number = 2, total = 5), countOf(running))
        assertEquals(StepCount(number = 3, total = 5), countOf(running.copy(reached = 2)))
    }

    @Test
    fun `a task that ended shows no counter, because the step list marks the step that is not confirmed`() {
        val plan = (1..5).map { Step("Settings", "Step $it") }
        val cause = TaskState("Data Saver", TaskStatus.INCOMPLETE, listOf(ask), "The control is not on the screen.", plan, reached = 2)
        assertNull(countOf(cause))
        assertNull(countOf(cause.copy(status = TaskStatus.STOPPED)))
    }

    @Test
    fun `no counter shows without a step on the step row or without a plan`() {
        val plan = (1..5).map { Step("Settings", "Step $it") }
        val running = TaskState("Data Saver", TaskStatus.RUNNING, listOf(ask), "Step 2", plan, reached = 1)
        assertNull(countOf(running.copy(steps = emptyList())))
        assertNull(countOf(running.copy(step = "")))
        assertNull(countOf(running.copy(status = TaskStatus.DONE, step = "", reached = 5)))
        assertNull(countOf(running.copy(reached = 5)))
    }

    @Test
    fun `the step row shows the step while the task works, the cause after a failure and the summary after the end`() {
        val plan = (1..5).map { Step("Settings", "Step $it") }
        val running = TaskState("Data Saver", TaskStatus.RUNNING, listOf(ask), "Step 2", plan, reached = 1)
        val done = running.copy(status = TaskStatus.DONE, step = "", reached = 5, result = SummaryResult("Data Saver is on."))
        assertEquals("Step 2", stepTextOf(running))
        assertEquals("Data Saver is on.", stepTextOf(done))
        assertEquals("Alamos stopped before the first step.", stepTextOf(done.copy(status = TaskStatus.STOPPED, reached = 0, result = SummaryResult("Alamos stopped before the first step."))))
        assertEquals("The control is not on the screen.", stepTextOf(running.copy(status = TaskStatus.INCOMPLETE, step = "The control is not on the screen.")))
    }

    @Test
    fun `the step row has no text for an ended task with no summary, and a ride result leaves the step row to the step`() {
        val plan = (1..5).map { Step("Uber", "Step $it") }
        val done = TaskState("Ride", TaskStatus.DONE, listOf(ask), "", plan, reached = 5)
        assertEquals("", stepTextOf(done))
        val ride = RideResult("Uber", "4 min away", "$", "18.40", Place("Mom's place", "14 Alder Street"), Place("Home", "221 Birch Road"))
        assertEquals("5 steps in 20 s", stepTextOf(done.copy(step = "5 steps in 20 s", result = ride)))
        assertEquals("", stepTextOf(done.copy(result = ride)))
    }
}
