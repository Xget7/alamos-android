package app.alamos.agent.domain.orchestrator

import app.alamos.agent.domain.command.At
import app.alamos.agent.domain.command.Label
import app.alamos.agent.domain.command.PackageName
import app.alamos.agent.domain.command.Plan
import app.alamos.agent.domain.command.Step
import app.alamos.agent.domain.command.StepClass
import app.alamos.agent.domain.command.WrittenGoal
import app.alamos.agent.domain.executor.FailureReason
import app.alamos.agent.domain.executor.RunOutcome
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TaskLedgerTest {
    private val settings = PackageName("com.android.settings")
    private val plan = Plan(3, listOf(
        Step.Open(settings),
        Step.Tap(At.Named(Label("Wi-Fi")), WrittenGoal.On(Label("Wi-Fi")), StepClass.REVERSIBLE),
    ))
    private var now = 1_000L

    private fun history(ledger: TaskLedger = MemoryTaskLedger("session-1")) =
        TaskHistory(ledger) { now++ }

    private fun request(id: String, text: String, source: InputSource = InputSource.VOICE) =
        UserRequest(RequestId(source, id), text)

    private fun accepted(admission: Admission): UserRequest = assertIs<Admission.Accepted>(admission).request

    @Test
    fun theFirstRequestStartsATaskWithTheProfileSessionAndTheTaskID() {
        val asked = accepted(history().add(request("a", "Open Settings"), TaskIntent.CONTINUE))

        assertEquals("session-1", asked.sessionId)
        assertTrue(asked.taskId != null)
        assertEquals(emptyList(), asked.earlier)
    }

    @Test
    fun aLaterRequestCarriesTheEarlierTurnsOfTheTask() {
        val history = history()
        accepted(history.add(request("a", "Open Settings"), TaskIntent.CONTINUE))
        history.planned("VOICE:a", PlannedRun("VOICE:a", plan))
        history.running("VOICE:a")
        history.ended("VOICE:a", RunOutcome.Done, 2)
        history.checked("VOICE:a", CheckResult.Confirmed("Settings is open."))

        val asked = accepted(history.add(request("b", "Open Bluetooth too"), TaskIntent.CONTINUE))

        assertEquals(
            listOf(TaskTurn("Open Settings", PlannedRun("VOICE:a", plan), CheckResult.Confirmed("Settings is open."))),
            asked.earlier,
        )
    }

    @Test
    fun aNewIntentStartsATaskAndKeepsTheOldTask() {
        val ledger = MemoryTaskLedger("session-1")
        val history = history(ledger)
        val first = accepted(history.add(request("a", "Open Settings"), TaskIntent.CONTINUE))
        val second = accepted(history.add(request("b", "Open Camera"), TaskIntent.NEW))

        assertNotEquals(first.taskId, second.taskId)
        assertEquals(emptyList(), second.earlier)
        assertEquals(2, ledger.size)
        assertEquals(second.taskId, ledger.selected()?.id)
    }

    @Test
    fun aCompletedRequestIsReplayedAndNotDispatchedAgain() {
        val history = history()
        accepted(history.add(request("a", "Open Settings"), TaskIntent.CONTINUE))
        history.planned("VOICE:a", PlannedRun("VOICE:a", plan))
        history.ended("VOICE:a", RunOutcome.Done, 2)

        val replay = history.add(request("a", "Open Settings"), TaskIntent.CONTINUE)

        assertEquals(TurnState.DONE, assertIs<Admission.Replayed>(replay).state)
    }

    @Test
    fun aDispatchedRequestIsSentAgainWithoutASecondTurn() {
        val history = history()
        accepted(history.add(request("a", "Open Settings"), TaskIntent.CONTINUE))
        accepted(history.add(request("b", "Open Wi-Fi"), TaskIntent.CONTINUE))

        val retry = accepted(history.add(request("a", "Open Settings"), TaskIntent.CONTINUE))

        assertEquals(listOf("Open Wi-Fi"), retry.earlier.map { it.request })
        assertEquals(2, history.current?.turns?.size)
    }

    @Test
    fun aDelayedCheckBindsToItsRequestAndNotTheNewestTurn() {
        val history = history()
        accepted(history.add(request("a", "Open Settings"), TaskIntent.CONTINUE))
        history.planned("VOICE:a", PlannedRun("VOICE:a", plan))
        history.ended("VOICE:a", RunOutcome.Done, 2)
        accepted(history.add(request("b", "Open Bluetooth too"), TaskIntent.CONTINUE))

        history.checked("VOICE:a", CheckResult.Confirmed("Settings is open."))

        val turns = checkNotNull(history.current).turns
        assertEquals(CheckResult.Confirmed("Settings is open."), turns.first().check)
        assertNull(turns.last().check)
    }

    @Test
    fun aFailureKeepsTheStepAndItsCause() {
        val history = history()
        accepted(history.add(request("a", "Open Settings"), TaskIntent.CONTINUE))
        history.planned("VOICE:a", PlannedRun("VOICE:a", plan))
        history.ended("VOICE:a", RunOutcome.Failed(1, FailureReason.TIMEOUT), 1)

        val turn = checkNotNull(history.current).turns.single()
        assertEquals(TurnState.FAILED, turn.state)
        assertEquals(1, turn.reached)
        assertEquals(FailureReason.TIMEOUT, turn.failure)
    }

    @Test
    fun theFactsRoundTripThroughTheJournalForm() {
        val turns = listOf(
            TurnRecord("VOICE:a", "Open Settings.", InputSource.VOICE, 1_000, TurnState.DONE, "VOICE:a", plan, 2,
                null, CheckResult.Confirmed("Settings is open.")),
            TurnRecord("CHAT:b", "Use Wi-Fi.", InputSource.CHAT, 2_000, TurnState.FAILED, "CHAT:b", plan, 1,
                FailureReason.NOT_FOUND, CheckResult.Unchecked("No screen.")),
        )

        val facts = TaskFacts.write(turns)
        val read = checkNotNull(TaskFacts.read(InputSource.VOICE, 500, facts))

        assertEquals(turns, read)
    }

    @Test
    fun factsThatAreNotTheJournalFormAreRejected() {
        assertNull(TaskFacts.read(InputSource.VOICE, 0, "not json"))
        assertNull(TaskFacts.read(InputSource.VOICE, 0, """{"turns":[]}"""))
        assertNull(TaskFacts.read(InputSource.VOICE, 0, """{"turns":[{"requestId":"a"}]}"""))
    }

    @Test
    fun aTurnWithOversizedTextIsShortenedAndTheTaskIsKept() {
        val long = "w".repeat(20_000)
        val turns = listOf(
            TurnRecord("VOICE:a", "Open Settings.", InputSource.VOICE, 1_000, TurnState.DONE),
            TurnRecord("CHAT:b", long, InputSource.CHAT, 2_000, TurnState.DONE, reply = long),
        )

        val read = checkNotNull(TaskFacts.read(InputSource.VOICE, 500, TaskFacts.write(turns)))

        assertEquals(turns.first(), read.first())
        assertEquals("CHAT:b", read.last().requestId)
        assertTrue(read.last().text.length < long.length && read.last().text.startsWith("www"))
        assertTrue(checkNotNull(read.last().reply).length < long.length)
    }

    @Test
    fun storedFactsWithMoreTurnsThanTheLimitKeepTheNewestTurns() {
        val turns = (1..25).map { TurnRecord("VOICE:$it", "Turn $it.", InputSource.VOICE, it.toLong(), TurnState.DONE) }

        val read = checkNotNull(TaskFacts.read(InputSource.VOICE, 0, TaskFacts.write(turns)))

        assertEquals(turns.takeLast(20), read)
    }

    @Test
    fun aRevisedClarificationReplacesThePendingRequest() {
        val history = history()
        accepted(history.add(request("a", "Get me a ride with Uber"), TaskIntent.CONTINUE))
        val revised = accepted(
            history.revise(request("b", "Get me a ride with Uber\nUser clarification: Use DiDi instead")),
        )

        assertEquals(emptyList(), revised.earlier)
        assertEquals(1, history.current?.turns?.size)
        assertEquals("VOICE:b", history.current?.turns?.single()?.requestId)
    }

    @Test
    fun theTaskKeepsTheNewestTwentyTurns() {
        val ledger = MemoryTaskLedger("session-1")
        val history = history(ledger)
        repeat(21) { index ->
            history.add(request("r$index", "Request $index"), TaskIntent.CONTINUE)
        }

        assertEquals(20, ledger.selected()?.turns?.size)
        assertEquals("Request 1", ledger.selected()?.turns?.first()?.text)
        assertEquals("Request 20", ledger.selected()?.turns?.last()?.text)
    }

    private class FaultyLedger(
        private val inner: TaskLedger = MemoryTaskLedger("session-1"),
    ) : TaskLedger by inner {
        var broken = false

        override fun save(task: TaskRecord) {
            if (broken) error("The journal is closed.")
            inner.save(task)
        }
    }

    @Test
    fun aRequestWithoutADurableTurnIsNotSent() {
        val broken = object : TaskLedger {
            override fun sessionId(): String = "session-1"
            override fun selected(): TaskRecord? = error("The journal is closed.")
            override fun find(taskId: String): TaskRecord? = error("The journal is closed.")
            override fun list(): List<TaskRecord> = error("The journal is closed.")
            override fun save(task: TaskRecord) = error("The journal is closed.")
            override fun select(taskId: String?) = error("The journal is closed.")
            override fun remove(taskId: String) = error("The journal is closed.")
        }
        val history = history(broken)
        history.load("session-1", null)

        assertIs<Admission.Unsaved>(history.add(request("a", "Open Settings"), TaskIntent.CONTINUE))
        assertNull(history.current)
    }

    @Test
    fun aRequestWithoutASessionIsNotSent() {
        var saved = 0
        val broken = object : TaskLedger {
            override fun sessionId(): String = error("The journal is closed.")
            override fun selected(): TaskRecord? = null
            override fun find(taskId: String): TaskRecord? = null
            override fun list(): List<TaskRecord> = emptyList()
            override fun save(task: TaskRecord) {
                saved++
            }

            override fun select(taskId: String?) = Unit
            override fun remove(taskId: String) = Unit
        }
        val history = history(broken)
        history.load(null, null)

        assertIs<Admission.Unsaved>(history.add(request("a", "Open Settings"), TaskIntent.CONTINUE))
        assertEquals(0, saved)
        assertNull(history.current)
    }

    @Test
    fun aRunKeepsGoingWhenALaterLedgerWriteFails() {
        val ledger = FaultyLedger()
        val history = history(ledger)
        val first = accepted(history.add(request("a", "Open Settings"), TaskIntent.CONTINUE))
        ledger.broken = true

        history.planned(first.id.key, PlannedRun("VOICE:a", plan))
        history.ended(first.id.key, RunOutcome.Done, 2)

        assertEquals(TurnState.DONE, history.current?.turns?.single()?.state)
        assertIs<Admission.Unsaved>(history.add(request("b", "Open Bluetooth too"), TaskIntent.CONTINUE))
        assertEquals(listOf("VOICE:a"), history.current?.turns?.map { it.requestId })
    }

    @Test
    fun aFreshWakeStartsATaskEvenWhenATaskIsSelected() {
        val history = history()
        val first = accepted(history.add(request("a", "Open Settings"), TaskIntent.CONTINUE))
        history.planned("VOICE:a", PlannedRun("VOICE:a", plan))
        history.ended("VOICE:a", RunOutcome.Done, 2)

        val wake = accepted(history.add(request("b", "Open Camera"), TaskIntent.WAKE))

        assertNotEquals(first.taskId, wake.taskId)
        assertEquals(emptyList(), wake.earlier)
    }

    @Test
    fun aReplyThatNamesTheSelectedTaskContinuesIt() {
        val history = history()
        val first = accepted(history.add(request("a", "Open Settings"), TaskIntent.CONTINUE))
        history.planned("VOICE:a", PlannedRun("VOICE:a", plan))
        history.ended("VOICE:a", RunOutcome.Done, 2)
        val reply = request("b", "Open Bluetooth too", InputSource.CHAT).copy(taskId = first.taskId)

        val answered = accepted(history.add(reply, TaskIntent.CONTINUE))

        assertEquals(first.taskId, answered.taskId)
        assertEquals(listOf("Open Settings"), answered.earlier.map { it.request })
    }

    @Test
    fun aReplyToAnotherTaskIsStaleAndChangesNoTask() {
        val ledger = MemoryTaskLedger("session-1")
        val history = history(ledger)
        val first = accepted(history.add(request("a", "Open Settings"), TaskIntent.CONTINUE))
        val other = accepted(history.add(request("b", "Open Camera"), TaskIntent.NEW))
        val reply = request("c", "Open Bluetooth too", InputSource.CHAT).copy(taskId = first.taskId)

        assertIs<Admission.Stale>(history.add(reply, TaskIntent.CONTINUE))
        assertEquals(other.taskId, history.current?.id)
        assertEquals(1, ledger.find(checkNotNull(first.taskId))?.turns?.size)
        assertEquals(1, ledger.find(checkNotNull(other.taskId))?.turns?.size)
    }

    @Test
    fun aReplyAfterARestartWithNoSelectedTaskIsStale() {
        val history = history()
        history.load("session-1", null)

        assertIs<Admission.Stale>(
            history.add(request("a", "Open Camera", InputSource.CHAT).copy(taskId = "task-1"), TaskIntent.CONTINUE),
        )
        assertNull(history.current)
    }

    @Test
    fun aClarificationReplyToAnotherTaskIsStale() {
        val history = history()
        val first = accepted(history.add(request("a", "Get me a ride with Uber"), TaskIntent.CONTINUE))
        accepted(history.add(request("b", "Open Camera"), TaskIntent.NEW))
        val revised = request("c", "Use DiDi instead", InputSource.CHAT).copy(taskId = first.taskId)

        assertIs<Admission.Stale>(history.revise(revised))
        assertEquals("Open Camera", history.current?.turns?.single()?.text)
    }

    @Test
    fun aResumedTurnNamesItsTask() {
        val history = history()
        accepted(history.add(request("a", "Open Settings"), TaskIntent.CONTINUE))
        val record = checkNotNull(history.current)

        val resumed = record.request(record.turns.single())

        assertEquals(record.id, resumed.taskId)
        assertEquals(TaskIntent.RESUME, resumed.intent)
    }

    @Test
    fun theSelectedTaskLoadsIntoANewHistory() {
        val ledger = MemoryTaskLedger("session-1")
        val first = history(ledger)
        accepted(first.add(request("a", "Open Settings"), TaskIntent.CONTINUE))
        first.planned("VOICE:a", PlannedRun("VOICE:a", plan))
        first.ended("VOICE:a", RunOutcome.Done, 2)

        val restarted = history(ledger)
        restarted.load("session-1", ledger.selected())

        assertEquals(first.current, restarted.current)
        assertFalse(checkNotNull(restarted.current).turns.single().state == TurnState.RUNNING)
    }

    @Test
    fun theTimeThatTheAgentReceivedARequestIsKeptOnceAndSurvivesTheJournalForm() {
        val ledger = MemoryTaskLedger("session-1")
        val history = history(ledger)
        accepted(history.add(request("a", "Hello"), TaskIntent.CONTINUE))
        now = 5_000

        assertEquals(5_000, history.received("VOICE:a"))
        assertEquals(5_000, history.received("VOICE:a"))
        assertNull(history.received("VOICE:unknown"))

        val turns = checkNotNull(ledger.selected()).turns
        assertEquals(5_000, turns.single().readAt)
        assertEquals(turns, TaskFacts.read(InputSource.VOICE, 500, TaskFacts.write(turns)))
    }
}
