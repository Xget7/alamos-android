package app.alamos.agent.ui.task

import app.alamos.agent.domain.command.Label
import app.alamos.agent.domain.command.Language
import app.alamos.agent.domain.command.PackageName
import app.alamos.agent.domain.command.Plan
import app.alamos.agent.domain.command.Step
import app.alamos.agent.domain.command.StepClass
import app.alamos.agent.domain.command.WrittenGoal
import app.alamos.agent.domain.executor.FailureReason
import app.alamos.agent.domain.orchestrator.TaskIntent
import app.alamos.agent.domain.orchestrator.TurnState
import app.alamos.task.ActivityState
import app.alamos.task.TaskStatus
import app.alamos.task.stops
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What the chat shows and sends when the phone task, the model and the user act at the same time. */
class ChatRaceTest {
    private val plan = Plan(
        Language.SHOW_VERSION,
        listOf(Step.Open(PackageName("com.android.settings")), Step.Reach(WrittenGoal.Shown(Label("Wi-Fi")), StepClass.READ)),
    )
    private val rig = ChatRig(plan, holdsOpening = true)

    private fun taskWorks() {
        assertTrue(rig.ask("t1", "Open Wi-Fi", TaskIntent.NEW))
        rig.startTask(0)
        assertEquals(TaskStatus.RUNNING, rig.state.status)
    }

    /** The user writes while the task works, so the turn ends and the task continues on its own. */
    private fun taskWorksOnItsOwn() {
        taskWorks()
        assertTrue(rig.ask("t2", "Is it done?"))
        rig.reply(1, "Not yet.")
    }

    private fun taskFails() = rig.failOpening(FailureReason.SESSION_CLOSED)

    private fun open(chat: String): Boolean {
        var opened = false
        rig.feed.open(chat) { opened = it }
        rig.loadChats()
        return opened
    }

    private fun turnState(id: String) = rig.ledger.list().flatMap { it.turns }.single { it.requestId == "CHAT:$id" }.state

    @Test
    fun `while Alamos answers after its task, Stop shows and the screen offers no Send`() {
        taskWorks()
        taskFails()

        assertEquals(TaskStatus.INCOMPLETE, rig.state.status)
        assertTrue(rig.state.stops)
        assertFalse(rig.state.acceptsTextReply)
        assertFalse(rig.ask("t2", "Only the cheapest"))

        rig.feed.stop()
        rig.settle()
        assertTrue(rig.cancelled(1))
        assertFalse(rig.state.stops)
        assertTrue(rig.state.acceptsTextReply)
        assertTrue(rig.ask("t3", "Only the cheapest"))
    }

    @Test
    fun `the report of a task is an open turn from its first moment`() {
        taskWorksOnItsOwn()
        assertEquals(TaskStatus.RUNNING, rig.state.status)
        taskFails()

        assertEquals(3, rig.rounds)
        assertTrue(rig.feed.running)
        assertTrue(rig.state.stops)
        assertFalse(rig.state.acceptsTextReply)

        rig.reply(2, "The task failed.")
        assertFalse(rig.feed.running)
        assertFalse(rig.state.stops)
        assertTrue(rig.state.acceptsTextReply)
    }

    @Test
    fun `a message that meets the report of a task waits below that report`() {
        taskWorksOnItsOwn()
        rig.failOpeningWhile(FailureReason.SESSION_CLOSED) { assertTrue(rig.ask("t3", "What time is it?")) }
        rig.words(2, "The task")

        assertEquals(listOf("alamos: The task", "user: What time is it?"), rig.bubbles().takeLast(2))
        assertFalse(rig.state.acceptsTextReply)

        rig.reply(2, " failed.")
        assertEquals(4, rig.rounds)
        rig.reply(3, "It is noon.")

        assertEquals(listOf("alamos: The task failed.", "user: What time is it?", "alamos: It is noon."), rig.bubbles().takeLast(3))
        assertTrue(rig.state.thread.mapNotNull { it.work }.all { it.endedAt != null })
    }

    @Test
    fun `Stop also stops the message that waits for the report`() {
        taskWorksOnItsOwn()
        rig.failOpeningWhile(FailureReason.SESSION_CLOSED) { rig.ask("t3", "What time is it?") }

        rig.feed.stop()
        rig.settle()

        assertEquals(3, rig.rounds)
        assertFalse(rig.feed.running)
        assertEquals("user: What time is it?", rig.bubbles().last())
        assertEquals(TurnState.STOPPED, turnState("t3"))
        assertEquals(TurnState.DONE, turnState("t2"))
        assertTrue(rig.state.thread.mapNotNull { it.work }.all { it.endedAt != null })
        assertTrue(rig.ask("t4", "Hello?"))
        assertEquals(4, rig.rounds)
    }

    @Test
    fun `another chat stops the report of the old task, and the next message goes to that chat`() {
        val trip = rig.savedChat("trip", "Plan my trip")
        taskWorksOnItsOwn()
        taskFails()

        assertTrue(open(trip))
        assertTrue(rig.cancelled(2))
        assertEquals(listOf("user: Plan my trip", "alamos: Sure."), rig.bubbles())
        assertFalse(rig.feed.running)

        assertTrue(rig.ask("t3", "Add a hotel"))
        assertEquals(trip, rig.sessionOf(3))
        rig.reply(3, "Which city?")
        assertEquals("alamos: Which city?", rig.bubbles().last())
        assertFalse(rig.feed.running)
    }

    @Test
    fun `another chat stops the turn that answers, and that turn stays stopped in its own chat`() {
        val trip = rig.savedChat("trip", "Plan my trip")
        rig.ask("t1", "Tell me a story", TaskIntent.NEW)
        rig.words(0, "Once")

        assertTrue(open(trip))

        assertTrue(rig.cancelled(0))
        assertEquals(TurnState.STOPPED, turnState("t1"))
        assertEquals(listOf("user: Plan my trip", "alamos: Sure."), rig.bubbles())
        assertTrue(rig.ask("t2", "Add a hotel"))
        assertEquals(trip, rig.sessionOf(1))
    }

    @Test
    fun `a new chat stops the turn that answers`() {
        rig.ask("t1", "Tell me a story", TaskIntent.NEW)
        rig.words(0, "Once")

        assertTrue(rig.feed.newChat())
        rig.settle()

        assertTrue(rig.cancelled(0))
        assertNull(rig.states.last())
        assertTrue(rig.ask("t2", "What time is it?"))
        assertFalse(rig.sessionOf(1) == rig.sessionOf(0))
        rig.reply(1, "It is noon.")
        assertEquals(listOf("user: What time is it?", "alamos: It is noon."), rig.bubbles())
    }

    @Test
    fun `a phone task keeps its chat open`() {
        val trip = rig.savedChat("trip", "Plan my trip")
        taskWorksOnItsOwn()

        assertTrue(rig.feed.working)
        assertFalse(open(trip))
        assertFalse(rig.feed.newChat())
        assertEquals("alamos: Not yet.", rig.bubbles().last())

        taskFails()
        assertFalse(rig.feed.working)
    }

    @Test
    fun `a chat that loads late does not replace what the user did after it`() {
        val trip = rig.savedChat("trip", "Plan my trip")
        rig.feed.open(trip) {}
        assertTrue(rig.feed.newChat())
        rig.loadChats()
        assertNull(rig.states.last())

        rig.feed.open(trip) {}
        assertTrue(rig.ask("t1", "What time is it?", TaskIntent.NEW))
        rig.loadChats()
        assertEquals(listOf("user: What time is it?"), rig.bubbles())
        assertFalse(rig.cancelled(0))
    }

    @Test
    fun `the row of a task that continues on its own has the result of that task`() {
        taskWorksOnItsOwn()
        assertEquals(ActivityState.RUNNING, rig.taskRow().state)

        taskFails()
        assertEquals(ActivityState.FAILED, rig.taskRow().state)
        assertEquals("start_task\nsession_closed", rig.taskRow().detail.lines().take(2).joinToString("\n"))
        rig.reply(2, "It failed.")
        assertEquals(ActivityState.FAILED, rig.taskRow().state)
    }

    @Test
    fun `a turn that fails does not fail the row of the task that still works`() {
        taskWorks()
        rig.ask("t2", "Is it done?")
        rig.cut(1)

        assertEquals(TaskStatus.RUNNING, rig.state.status)
        assertEquals(ActivityState.RUNNING, rig.taskRow().state)

        taskFails()
        assertEquals(ActivityState.FAILED, rig.taskRow().state)
        assertFalse(rig.feed.running)
    }

    @Test
    fun `the picture of a step shows before the next step starts`() {
        val shown = ChatRig(plan)
        shown.ask("t1", "Open Wi-Fi", TaskIntent.NEW)
        shown.startTask(0)

        assertTrue(shown.states.filterNotNull().any { it.snapshots.size == 1 && it.reached == 0 })
    }
}
