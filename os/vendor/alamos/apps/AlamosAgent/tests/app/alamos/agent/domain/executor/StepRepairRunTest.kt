package app.alamos.agent.domain.executor

import app.alamos.agent.domain.command.At
import app.alamos.agent.domain.command.Cause
import app.alamos.agent.domain.command.CheckText
import app.alamos.agent.domain.command.DeviceKey
import app.alamos.agent.domain.command.Element
import app.alamos.agent.domain.command.Flag
import app.alamos.agent.domain.command.Key
import app.alamos.agent.domain.command.Label
import app.alamos.agent.domain.command.Language
import app.alamos.agent.domain.command.PackageName
import app.alamos.agent.domain.command.Plan
import app.alamos.agent.domain.command.RepairSchema
import app.alamos.agent.domain.command.Role
import app.alamos.agent.domain.command.Screen
import app.alamos.agent.domain.command.ScrollDirection
import app.alamos.agent.domain.command.Step
import app.alamos.agent.domain.command.StepClass
import app.alamos.agent.domain.command.WrittenGoal
import app.alamos.agent.domain.json.JsonText
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StepRepairRunTest {
    private val clock = PackageName("com.android.deskclock")

    private class QueueExecutor : Executor {
        private val tasks = ConcurrentLinkedQueue<Runnable>()

        override fun execute(command: Runnable) {
            tasks.add(command)
        }

        fun drain() {
            while (true) (tasks.poll() ?: return).run()
        }
    }

    private class FakeScreen(var screen: Screen) : HiddenScreen {
        val actions = mutableListOf<String>()
        var onAction: (String) -> Unit = {}
        var result = ActionResult.DONE
        var holdReads = false
        override fun tapThumbnail(app: PackageName, element: Element) = byteArrayOf(element.handle.toByte())
        override fun stepThumbnail(app: PackageName) = byteArrayOf(0)
        var frameCount = 0
        var allowFrame = true
        var beforeFrame: () -> Unit = {}
        override fun repairVisionAllowed() = allowFrame
        override fun decisionFrame(app: PackageName, done: (String?) -> Unit): Deadline {
            frameCount++
            beforeFrame()
            done("jpeg")
            return Deadline {}
        }
        var heldRead: ((Screen?) -> Unit)? = null
        private var changed: ((ScreenEvent) -> Unit)? = null

        override fun watch(changed: (ScreenEvent) -> Unit): Watch {
            this.changed = changed
            return Watch { this.changed = null }
        }

        override fun read(app: PackageName?, done: (Screen?) -> Unit) {
            if (holdReads) heldRead = done else done(screen)
        }

        override fun open(app: PackageName, done: (ActionResult) -> Unit) = act("open ${app.name}", done)

        override fun tap(element: Element, mayOrderOrPay: Boolean, done: (ActionResult) -> Unit) = act("tap ${element.handle}", done)

        override fun scroll(app: PackageName, direction: ScrollDirection, done: (ActionResult) -> Unit) = act("scroll $direction", done)

        override fun type(element: Element, text: String, done: (ActionResult) -> Unit) = act("type ${element.handle} $text", done)

        override fun touch(element: Element, touch: Touch, mayOrderOrPay: Boolean, done: (ActionResult) -> Unit) = act("$touch ${element.handle}", done)

        override fun submitSearch(app: PackageName, query: String, done: (ActionResult) -> Unit) = act("search", done)

        override fun press(app: PackageName, key: DeviceKey, done: (ActionResult) -> Unit) = act("press $key", done)

        private fun act(action: String, done: (ActionResult) -> Unit) {
            actions += action
            onAction(action)
            done(if (action.startsWith("open")) ActionResult.DONE else result)
        }

        fun change(next: Screen) {
            screen = next
            changed?.invoke(ScreenEvent(null))
        }
    }

    private class FakeDeadlines : Deadlines {
        val steps = mutableListOf<() -> Unit>()

        override fun forStep(verb: app.alamos.agent.domain.command.Verb, expired: () -> Unit): ScheduledDeadline {
            steps += expired
            return ScheduledDeadline({ false }) {}
        }

        override fun forScreenRecovery(expired: () -> Unit) = ScheduledDeadline({ false }) {}

        override fun forFinalRead(expired: () -> Unit) = ScheduledDeadline({ false }) {}

        override fun recoverRead(attempt: Int, retry: () -> Unit): ScheduledDeadline? = null
    }

    private class Recorder : RunListener {
        val frames = mutableListOf<StepFrame>()
        override fun onStepFrame(frame: StepFrame) { frames += frame }
        val events = mutableListOf<RunEvent>()

        override fun onEvent(event: RunEvent) {
            events += event
        }

        val outcome get() = (events.last() as RunEvent.Ended).outcome
    }

    private class MemoryJournal : Journal {
        val records = mutableListOf<JournalRecord>()

        override fun write(record: JournalRecord) {
            records += record
        }
    }

    private class FakeRepair : StepRepair {
        val requests = mutableListOf<StepRepairRequest>()
        val answers = ArrayDeque<String?>()
        var cancelled = 0
        var answer: ((Any?) -> Unit)? = null
        var hold = false
        var supervision = false
        override fun supportsSupervision() = supervision

        override fun repair(request: StepRepairRequest, done: (Any?) -> Unit): DecisionCall {
            requests += request
            if (hold) answer = done else done(answers.removeFirst()?.let(JsonText::read))
            return DecisionCall { cancelled++ }
        }
    }

    private val serial = QueueExecutor()
    private val deadlines = FakeDeadlines()
    private val journal = MemoryJournal()
    private val events = Recorder()
    private val repair = FakeRepair()

    private fun item(handle: Int, text: String) = Element(handle, Role.ITEM, setOf(Flag.TAP), text = text)

    private fun screenOf(vararg elements: Element) = Screen(clock, elements.toList())

    private fun tap(at: String, goal: WrittenGoal, stepClass: StepClass = StepClass.READ) = Step.Tap(At.Named(Label(at)), goal, stepClass)

    private fun shown(text: String) = WrittenGoal.Shown(Label(text))

    private fun plan(vararg steps: Step) = Plan(1, listOf(Step.Open(clock)) + steps)

    private fun run(
        screen: FakeScreen,
        plan: Plan,
        repairer: StepRepair? = repair,
        goal: String? = GOAL,
        consent: TaskConsent = TaskConsent.NONE,
    ): PlanRun {
        val runner = PlanRunner(
            HiddenScreens { screen }, deadlines, journal, serial, MemoryPendingTransfers(), stepRepair = repairer,
        )
        val run = runner.run("run", plan, goal, events, consent)
        serial.drain()
        return run
    }

    private fun expire() {
        deadlines.steps.last().invoke()
        serial.drain()
    }

    private val delete = tap("Delete", shown("Deleted"), StepClass.IRREVERSIBLE)
    private val deleteAnswer = """{"do":"tap","at":2,"goal":{"shown":"Deleted"},"class":"irreversible"}"""

    @Test
    fun `an approved tap that appears late runs once even if its result is unknown`() {
        val screen = FakeScreen(screenOf(item(1, "Alarm A")))
        repair.answers += deleteAnswer
        run(screen, plan(delete), consent = TaskConsent.ORDER_OR_PAY)
        screen.screen = screenOf(item(1, "Alarm A"), item(2, "Delete"))
        expire()
        assertEquals(listOf("tap 2"), screen.actions)
        expire()
        assertEquals(1, repair.requests.size)
        assertEquals(listOf(1), repairs())
        assertIs<RunOutcome.Failed>(events.outcome)
    }

    @Test
    fun `changing the item during an approved recovery cancels the tap`() {
        val screen = FakeScreen(screenOf(item(1, "Alarm A")))
        repair.hold = true
        run(screen, plan(delete), consent = TaskConsent.ORDER_OR_PAY)
        screen.screen = screenOf(item(1, "Alarm A"), item(2, "Delete"))
        expire()
        screen.screen = screenOf(item(1, "Alarm B"), item(2, "Delete"))
        requireNotNull(repair.answer)(JsonText.read(deleteAnswer))
        serial.drain()
        assertTrue(screen.actions.isEmpty())
        assertIs<RunOutcome.Failed>(events.outcome)
    }

    @Test
    fun `supervisor can select the approved Call item but cannot replace it with another action`() {
        recoverCall(supervise = true)
        assertEquals(listOf(false, true), repair.requests.map { it.supervise })
        assertEquals(RunOutcome.Done, events.outcome)
    }

    @Test
    fun `a recovered call without dialing evidence never redials or asks the supervisor`() {
        recoverCall(supervise = false)
        expire()
        assertEquals(listOf(false), repair.requests.map { it.supervise })
        assertEquals(FailureReason.EFFECT_UNKNOWN, assertIs<RunOutcome.Failed>(events.outcome).reason)
    }

    private fun recoverCall(supervise: Boolean) {
        val wa = PackageName("com.whatsapp")
        val chat = WrittenGoal.Shown(Label("Message"), app.alamos.agent.domain.command.Evidence(Role.EDIT, Label("Casey")))
        val plan = Plan(1, listOf(Step.Open(wa), Step.Reach(chat, StepClass.READ),
            tap("Voice call", shown("Start voice call?"), StepClass.IRREVERSIBLE),
            tap("Call", shown("Leave call"), StepClass.IRREVERSIBLE)))
        val screen = FakeScreen(Screen(wa, listOf(item(1, "Casey").copy(verticalCenter = 80),
            item(2, "Voice call").copy(role = Role.BTN, verticalCenter = 80, height = 90),
            Element(3, Role.EDIT, emptySet(), hint = "Message"))))
        screen.onAction = { action -> screen.screen = when (action) {
            "tap 2" -> Screen(wa, listOf(item(4, "Start voice call?"), item(5, "Call"), item(6, "Delete")))
            "tap 5" -> if (supervise) Screen(wa, listOf(item(7, "Casey"), item(8, "Leave call").copy(role = Role.BTN)))
                else screen.screen
            else -> error(action)
        } }
        repair.supervision = true
        if (supervise) repair.answers += """{"do":"tap","at":3,"goal":{"shown":"Leave call"},"class":"irreversible"}"""
        repair.answers += """{"do":"tap","at":"Call","goal":{"shown":"Leave call"},"class":"irreversible"}"""
        run(screen, plan, consent = TaskConsent.ORDER_OR_PAY)
        assertEquals(listOf("tap 2", "tap 5"), screen.actions)
    }

    private fun repairs() = journal.records.filterIsInstance<JournalRecord.Before>().mapNotNull { it.repair }

    @Test
    fun `a different screen after capture discards the pending review`() {
        val screen = FakeScreen(screenOf(item(1, "New alarm")))
        screen.beforeFrame = { screen.screen = screenOf(item(2, "Other")) }
        repair.supervision = true
        repair.answers.addLast(null)
        run(screen, plan(tap("Add alarm", shown("Cancel"))))
        expire()
        assertEquals(1, repair.requests.size)
        assertTrue(events.outcome is RunOutcome.Failed)
    }

    @Test
    fun `revoking image access during capture sends only the step and stops on supervisor failure`() {
        val screen = FakeScreen(screenOf(item(1, "New alarm")))
        screen.beforeFrame = { screen.allowFrame = false }
        repair.supervision = true
        repair.answers.addLast(null)
        repair.answers.addLast(null)
        run(screen, plan(tap("Add alarm", shown("Cancel"))))
        expire()
        assertEquals(listOf(false, true), repair.requests.map { it.supervise })
        assertTrue(repair.requests.all { it.screenshotJpeg == null })
        assertTrue(events.outcome is RunOutcome.Failed)
    }

    @Test
    fun `an unavailable executor escalates only the failed step with one fresh frame`() {
        val screen = FakeScreen(screenOf(item(1, "New alarm")))
        screen.onAction = { screen.change(screenOf(item(2, "Cancel"))) }
        repair.supervision = true
        repair.answers.addLast(null)
        repair.answers += """{"do":"tap","at":1,"goal":{"shown":"Cancel"},"class":"read"}"""
        run(screen, plan(tap("Add alarm", shown("Cancel"))))
        expire()
        assertEquals(listOf(false, true), repair.requests.map { it.supervise })
        assertEquals(listOf(null, "jpeg"), repair.requests.map { it.screenshotJpeg })
        assertEquals(1, screen.frameCount)
        assertEquals(repair.requests.first().step, repair.requests.last().step)
        assertEquals(listOf("tap 1"), screen.actions)
        assertEquals(RunOutcome.Done, events.outcome)
    }

    @Test
    fun `a blocked step does not upload a frame or ask another provider`() {
        val screen = FakeScreen(screenOf(item(1, "New alarm")))
        repair.supervision = true
        repair.answers += """{"do":"escalate","why":"blocked"}"""
        run(screen, plan(tap("Add alarm", shown("Cancel"))))
        expire()
        assertEquals(1, repair.requests.size)
        assertEquals(0, screen.frameCount)
        assertTrue(screen.actions.isEmpty())
    }

    @Test
    fun `a step that does not find its target asks for a repair, runs it and ends done when the planned goal holds`() {
        val screen = FakeScreen(screenOf(item(1, "New alarm")))
        screen.onAction = { if (it == "tap 1") screen.change(screenOf(item(2, "Cancel"))) }
        repair.answers += """{"do":"tap","at":1,"goal":{"shown":"Cancel"},"class":"read"}"""

        run(screen, plan(tap("Add alarm", shown("Cancel"))))
        expire()

        val request = repair.requests.single()
        assertEquals(GOAL, request.goal)
        assertEquals(tap("Add alarm", shown("Cancel")), request.step)
        assertEquals(FailureReason.NOT_FOUND, request.cause)
        assertTrue("\"New alarm\"" in request.screen)
        assertEquals(emptyList(), request.tried)
        assertEquals(listOf("tap 1"), screen.actions)
        assertEquals(listOf(1), repairs())
        assertEquals(RunOutcome.Done, events.outcome)
        assertTrue(RunEvent.ScreenAction(1, StepRepair.ACTIVITY) in events.events)
    }

    @Test
    fun `a repair step whose goal already holds before its action still acts, and the planned step then checks its own goal`() {
        val screen = FakeScreen(screenOf(item(1, "New alarm"), item(2, "Bedtime")))
        screen.onAction = { if (it == "tap 1") screen.change(screenOf(item(1, "New alarm"), item(3, "Cancel"))) }
        repair.answers += """{"do":"tap","at":1,"goal":{"shown":"Bedtime"},"class":"read"}"""

        run(screen, plan(tap("Add alarm", shown("Cancel"))))
        expire()

        assertEquals(listOf("tap 1"), screen.actions)
        assertEquals(RunOutcome.Done, events.outcome)
    }

    @Test
    fun `after a repair step with another goal the planned step runs again on the new screen`() {
        val screen = FakeScreen(screenOf(item(1, "Bedtime")))
        screen.onAction = {
            if (it == "scroll FORWARD") screen.change(screenOf(item(2, "Alarm")))
            if (it == "tap 2") screen.change(screenOf(item(3, "Ringtone")))
        }
        repair.answers += """{"do":"scroll","direction":"forward","goal":{"shown":"Alarm"}}"""

        run(screen, plan(tap("Alarm", shown("Ringtone"))))
        expire()

        assertEquals(listOf("scroll FORWARD", "tap 2"), screen.actions)
        assertEquals(RunOutcome.Done, events.outcome)
    }

    @Test
    fun `done after a repair step that succeeded ends the planned step done when its target is gone for good`() {
        val screen = FakeScreen(screenOf(item(1, "Text mode")))
        screen.onAction = { if (it == "tap 1") screen.change(screenOf(item(2, "hour"))) }
        repair.answers += """{"do":"tap","at":1,"goal":{"shown":"hour"},"class":"read"}"""
        repair.answers += """{"do":"done"}"""

        run(screen, plan(tap("Dial 7", shown("Seven")), tap("hour", shown("Typed"))))
        expire()
        expire()

        assertEquals(2, repair.requests.size)
        assertEquals(listOf(StepResult.Done), repair.requests.last().tried.map { assertIs<RepairTry.Ran>(it).result })
        assertEquals(listOf("tap 1", "tap 2"), screen.actions)
        assertTrue(RunEvent.StepDone(1) in events.events)
    }

    @Test
    fun `done before any repair step succeeded goes back to the repairer as a rejected answer`() {
        val screen = FakeScreen(screenOf(item(1, "New alarm")))
        repair.answers += """{"do":"done"}"""
        repair.answers += """{"do":"escalate","why":"no_way"}"""

        run(screen, plan(tap("Add alarm", shown("Cancel"))))
        expire()

        val rejected = assertIs<RepairTry.Rejected>(repair.requests.last().tried.single())
        assertEquals(mapOf("do" to "done"), rejected.answer)
        assertTrue(rejected.errors.single().isNotBlank())
        assertEquals(EscalationKind.ESCALATED, assertIs<RunOutcome.Failed>(events.outcome).escalation?.kind)
    }

    @Test
    fun `escalate ends the run with the cause, the history and the reason of the planned step`() {
        val screen = FakeScreen(screenOf(item(1, "New alarm")))
        repair.answers += """{"do":"escalate","why":"no_way"}"""

        run(screen, plan(tap("Add alarm", shown("Cancel"))))
        expire()

        val failed = assertIs<RunOutcome.Failed>(events.outcome)
        assertEquals(1, failed.index)
        assertEquals(FailureReason.NOT_FOUND, failed.reason)
        assertEquals(Escalation(EscalationKind.ESCALATED, Cause.NO_WAY, emptyList()), failed.escalation)
        assertEquals(emptyList(), screen.actions)
    }

    @Test
    fun `an escalation writes its own journal row after the failed result of the step`() {
        val screen = FakeScreen(screenOf(item(1, "New alarm")))
        repair.answers += """{"do":"escalate","why":"no_way"}"""

        run(screen, plan(tap("Add alarm", shown("Cancel"))))
        expire()

        val row = assertIs<JournalRecord.Escalated>(journal.records.last())
        val failed = assertIs<JournalRecord.NoAction>(journal.records[journal.records.size - 2])
        assertEquals(failed.step, row.step)
        assertEquals(StepResult.Failed(FailureReason.NOT_FOUND), failed.result)
        assertEquals(Escalation(EscalationKind.ESCALATED, Cause.NO_WAY, emptyList()), row.escalation)
    }

    @Test
    fun `a repair answer that the phone rejects never runs and goes back to the repairer with the errors of the check`() {
        val screen = FakeScreen(screenOf(item(1, "New alarm")))
        screen.onAction = { if (it == "tap 1") screen.change(screenOf(item(2, "Cancel"))) }
        repair.answers += """{"do":"tap","at":1,"goal":{"shown":"New alarm"},"class":"read"}"""
        repair.answers += """{"do":"tap","at":1,"goal":{"shown":"Cancel"},"class":"read"}"""

        run(screen, plan(tap("Add alarm", shown("Cancel"))))
        expire()

        assertEquals(2, repair.requests.size)
        val rejected = assertIs<RepairTry.Rejected>(repair.requests.last().tried.single())
        assertTrue(rejected.errors.single().startsWith("step.goal.shown"))
        assertEquals(listOf("tap 1"), screen.actions)
        assertEquals(RunOutcome.Done, events.outcome)
    }

    @Test
    fun `rejected answers count against the step budget and end the run as no budget`() {
        val screen = FakeScreen(screenOf(item(1, "New alarm")))
        repeat(StepRepair.PER_STEP) { repair.answers += """{"do":"read_rows"}""" }

        run(screen, plan(tap("Add alarm", shown("Cancel"))))
        expire()

        assertEquals(StepRepair.PER_STEP, repair.requests.size)
        val failed = assertIs<RunOutcome.Failed>(events.outcome)
        assertEquals(EscalationKind.NO_BUDGET, failed.escalation?.kind)
        assertEquals(StepRepair.PER_STEP, failed.escalation?.tried?.filterIsInstance<RepairTry.Rejected>()?.size)
        assertEquals(emptyList(), screen.actions)
    }

    @Test
    fun `no answer from the repair service ends the run as unavailable`() {
        val screen = FakeScreen(screenOf(item(1, "New alarm")))
        repair.answers += null

        run(screen, plan(tap("Add alarm", shown("Cancel"))))
        expire()

        assertEquals(EscalationKind.UNAVAILABLE, assertIs<RunOutcome.Failed>(events.outcome).escalation?.kind)
    }

    @Test
    fun `a failed repair goes back to the repairer with its result, and the run ends when the step budget is spent`() {
        val screen = FakeScreen(screenOf(item(1, "New alarm")))
        val useless = """{"do":"tap","at":"New alarm","goal":{"shown":"Never"},"class":"read"}"""
        repeat(StepRepair.PER_STEP) { repair.answers += useless }

        run(screen, plan(tap("Add alarm", shown("Cancel"))))
        repeat(StepRepair.PER_STEP + 1) { expire() }

        assertEquals(StepRepair.PER_STEP, repair.requests.size)
        assertEquals((0 until StepRepair.PER_STEP).toList(), repair.requests.map { it.tried.size })
        val tried = assertIs<RepairTry.Ran>(repair.requests.last().tried.first())
        assertEquals(tap("New alarm", shown("Never")), tried.step)
        assertEquals(StepResult.Failed(FailureReason.TIMEOUT), tried.result)
        val failed = assertIs<RunOutcome.Failed>(events.outcome)
        assertEquals(EscalationKind.NO_BUDGET, failed.escalation?.kind)
        assertEquals(StepRepair.PER_STEP, failed.escalation?.tried?.size)
        assertEquals((1..StepRepair.PER_STEP).toList(), repairs())
    }

    @Test
    fun `a step on a screen with a password field fails without a repair`() {
        val pin = Element(1, Role.EDIT, setOf(Flag.TAP, Flag.PASSWORD), hint = "PIN")
        val screen = FakeScreen(screenOf(pin))

        run(screen, plan(tap("Add alarm", shown("Cancel"))))
        expire()

        assertEquals(emptyList(), repair.requests)
        assertNull(assertIs<RunOutcome.Failed>(events.outcome).escalation)
    }

    @Test
    fun `a refused step and a step without a user goal fail without a repair`() {
        val pay = FakeScreen(screenOf(item(1, "Pay now")))
        run(pay, plan(tap("Pay now", shown("Paid"))))
        assertEquals(FailureReason.REFUSED, assertIs<RunOutcome.Failed>(events.outcome).reason)

        val alarm = FakeScreen(screenOf(item(1, "New alarm")))
        run(alarm, plan(tap("Add alarm", shown("Cancel"))), goal = null)
        expire()

        assertEquals(emptyList(), repair.requests)
    }

    @Test
    fun `a step that cannot be undone never gets a repair, also when its goal does not show after the action`() {
        val screen = FakeScreen(screenOf(item(1, "Send")))

        run(screen, plan(tap("Send", shown("Sent"), StepClass.IRREVERSIBLE)), consent = TaskConsent.ORDER_OR_PAY)
        expire()

        assertEquals(listOf("tap 1"), screen.actions)
        assertEquals(emptyList(), repair.requests)
        assertEquals(FailureReason.TIMEOUT, assertIs<RunOutcome.Failed>(events.outcome).reason)
    }

    @Test
    fun `stop during a repair request cancels it and ends the run as stopped`() {
        val screen = FakeScreen(screenOf(item(1, "New alarm")))
        repair.hold = true

        val run = run(screen, plan(tap("Add alarm", shown("Cancel"))))
        expire()
        run.stop()
        serial.drain()
        requireNotNull(repair.answer)(JsonText.read("""{"do":"tap","at":1,"goal":{"shown":"Cancel"},"class":"read"}"""))
        serial.drain()

        assertEquals(1, repair.cancelled)
        assertEquals(RunOutcome.Stopped, events.outcome)
        assertEquals(emptyList(), screen.actions)
    }

    @Test
    fun `the run budget bounds the repairs of all steps together`() {
        val screen = FakeScreen(screenOf(item(1, "New alarm")))
        var taps = 0
        screen.onAction = {
            taps++
            screen.change(screenOf(item(1, "New alarm"), item(2, "Done $taps")))
        }
        val steps = (1..StepRepair.PER_RUN + 1).map { tap("Missing $it", shown("Done $it")) }
        (1..StepRepair.PER_RUN).forEach { repair.answers += """{"do":"tap","at":"New alarm","goal":{"shown":"Done $it"},"class":"read"}""" }

        run(screen, Plan(1, listOf(Step.Open(clock)) + steps))
        repeat(StepRepair.PER_RUN + 1) { expire() }

        assertEquals(StepRepair.PER_RUN, repair.requests.size)
        val failed = assertIs<RunOutcome.Failed>(events.outcome)
        assertEquals(StepRepair.PER_RUN + 1, failed.index)
        assertEquals(EscalationKind.NO_BUDGET, failed.escalation?.kind)
    }

    private fun lateRows() = journal.records.filter {
        (it as? JournalRecord.After)?.result == StepResult.DoneLate || (it as? JournalRecord.NoAction)?.result == StepResult.DoneLate
    }

    private fun assertDoneLate(record: JournalRecord) {
        assertEquals(StepResult.DoneLate, (record as? JournalRecord.After)?.result ?: assertIs<JournalRecord.NoAction>(record).result)
        assertEquals(RunOutcome.Done, events.outcome)
        assertEquals(emptyList(), repair.requests)
        assertTrue(RunEvent.StepDone(1) in events.events)
        assertTrue(events.events.none { it is RunEvent.ScreenAction })
    }

    @Test
    fun `a step that reaches its deadline after its action ends done late when its goal holds on the fresh read`() {
        val screen = FakeScreen(screenOf(item(1, "Add alarm")))

        run(screen, plan(tap("Add alarm", shown("Cancel"))))
        screen.screen = screenOf(item(2, "Cancel"))
        expire()

        assertEquals(listOf("tap 1"), screen.actions)
        assertIs<JournalRecord.After>(lateRows().single())
        assertDoneLate(lateRows().single())
    }

    @Test
    fun `a failed action whose goal holds on the fresh read ends done late`() {
        val screen = FakeScreen(screenOf(item(1, "Add alarm")))
        screen.result = ActionResult.FAILED
        screen.onAction = { if (it == "tap 1") screen.screen = screenOf(item(2, "Cancel")) }

        run(screen, plan(tap("Add alarm", shown("Cancel"))))

        assertIs<JournalRecord.After>(lateRows().single())
        assertDoneLate(lateRows().single())
    }

    @Test
    fun `a target that is not found or found twice ends done late without an action when the goal holds on the fresh read`() {
        val screen = FakeScreen(screenOf(item(1, "New alarm")))

        run(screen, plan(tap("Add alarm", shown("Cancel"))))
        screen.screen = screenOf(item(2, "Cancel"))
        expire()

        assertIs<JournalRecord.NoAction>(lateRows().single())
        assertDoneLate(lateRows().single())

        journal.records.clear()
        events.events.clear()
        val twice = FakeScreen(screenOf(item(1, "Add alarm"), item(2, "Add alarm")))
        run(twice, plan(tap("Add alarm", shown("Cancel"))))
        twice.screen = screenOf(item(3, "Cancel"))
        expire()

        assertIs<JournalRecord.NoAction>(lateRows().single())
        assertDoneLate(lateRows().single())
        assertEquals(emptyList(), screen.actions + twice.actions)
    }

    @Test
    fun `a repair step that fails ends the planned step done late when the planned goal holds on the fresh read`() {
        val screen = FakeScreen(screenOf(item(1, "New alarm")))
        repair.answers += """{"do":"tap","at":1,"goal":{"shown":"Sheet"},"class":"read"}"""

        run(screen, plan(tap("Add alarm", shown("Cancel"))))
        expire()
        screen.screen = screenOf(item(2, "Cancel"))
        expire()

        assertEquals(1, repair.requests.size)
        assertEquals(listOf("tap 1"), screen.actions)
        assertEquals(StepResult.DoneLate, assertIs<JournalRecord.After>(lateRows().single()).result)
        assertEquals(RunOutcome.Done, events.outcome)
    }

    @Test
    fun `a goal that holds on the fresh read does not count against the repair budgets`() {
        val screen = FakeScreen(screenOf(item(1, "New alarm")))
        screen.onAction = { if (it == "tap 1") screen.change(screenOf(item(2, "Cancel"))) }
        val late = (1..StepRepair.PER_RUN).map { tap("Missing $it", shown("Done $it")) }
        repair.answers += """{"do":"tap","at":1,"goal":{"shown":"Cancel"},"class":"read"}"""

        run(screen, Plan(1, listOf(Step.Open(clock)) + late + tap("Add alarm", shown("Cancel"))))
        (1..StepRepair.PER_RUN).forEach {
            screen.screen = screenOf(item(1, "New alarm"), item(3, "Done $it"))
            expire()
        }
        expire()

        assertEquals(StepRepair.PER_RUN, lateRows().size)
        assertEquals(1, repair.requests.size)
        assertEquals(RunOutcome.Done, events.outcome)
    }

    @Test
    fun `a step that cannot be undone keeps its timeout also when its goal holds on a later read`() {
        val screen = FakeScreen(screenOf(item(1, "Send")))

        run(screen, plan(tap("Send", shown("Sent"), StepClass.IRREVERSIBLE)), consent = TaskConsent.ORDER_OR_PAY)
        screen.screen = screenOf(item(2, "Sent"))
        expire()

        assertEquals(emptyList(), lateRows())
        assertEquals(FailureReason.TIMEOUT, assertIs<RunOutcome.Failed>(events.outcome).reason)
    }

    @Test
    fun `stop during the fresh read ends the run as stopped and ignores a goal that holds on the late answer`() {
        val screen = FakeScreen(screenOf(item(1, "Add alarm")))

        val run = run(screen, plan(tap("Add alarm", shown("Cancel"))))
        screen.holdReads = true
        expire()
        run.stop()
        serial.drain()
        requireNotNull(screen.heldRead)(screenOf(item(2, "Cancel")))
        serial.drain()

        assertEquals(RunOutcome.Stopped, events.outcome)
        assertEquals(emptyList(), lateRows())
        assertEquals(emptyList(), repair.requests)
        assertEquals(StepResult.Stopped, journal.records.filterIsInstance<JournalRecord.After>().last().result)
        assertTrue(RunEvent.StepDone(1) !in events.events)
    }

    @Test
    fun `a fresh read without a screen ends the step failed without a repair`() {
        val screen = FakeScreen(screenOf(item(1, "Add alarm")))

        run(screen, plan(tap("Add alarm", shown("Cancel"))))
        screen.holdReads = true
        expire()
        requireNotNull(screen.heldRead)(null)
        serial.drain()

        assertEquals(emptyList(), lateRows())
        assertEquals(emptyList(), repair.requests)
        assertEquals(FailureReason.TIMEOUT, assertIs<RunOutcome.Failed>(events.outcome).reason)
    }

    private fun reach(goal: WrittenGoal, stepClass: StepClass = StepClass.REVERSIBLE) = Step.Reach(goal, stepClass)

    private fun reachPlan(vararg steps: Step) = Plan(Language.REACH_VERSION, listOf(Step.Open(clock)) + steps)

    @Test
    fun `a blank app waits for the next event and resolves a visible target without inference`() {
        val screen = FakeScreen(screenOf())
        run(screen, reachPlan(reach(shown("7:30 AM"))))
        assertTrue(repair.requests.isEmpty())
        screen.change(screenOf(item(1, "7:30 AM")))
        serial.drain()
        assertEquals(RunOutcome.Done, events.outcome)
        assertTrue(repair.requests.isEmpty())
        assertTrue(screen.actions.isEmpty())
    }

    @Test
    fun `a blank window at the deadline does not spend a repair request`() {
        val screen = FakeScreen(screenOf())
        run(screen, reachPlan(reach(shown("7:30 AM"))))
        expire()
        assertEquals(FailureReason.TIMEOUT, assertIs<RunOutcome.Failed>(events.outcome).reason)
        assertTrue(repair.requests.isEmpty())
        assertTrue(screen.actions.isEmpty())
    }

    @Test
    fun `a reach step whose goal already shows is skipped without the agent`() {
        val screen = FakeScreen(screenOf(item(1, "7:30 AM")))

        run(screen, reachPlan(reach(shown("7:30 AM"))))

        assertEquals(RunOutcome.Done, events.outcome)
        assertTrue(RunEvent.StepSkipped(1) in events.events)
        assertEquals(emptyList(), repair.requests)
        assertEquals(emptyList(), screen.actions)
    }

    @Test
    fun `a reach step whose goal does not show goes to the agent at once with the cause delegated and runs no planned action`() {
        val screen = FakeScreen(screenOf(item(1, "Add alarm")))
        screen.onAction = { if (it == "tap 1") screen.change(screenOf(item(2, "7:30 AM"))) }
        repair.answers += """{"do":"tap","at":1,"goal":{"shown":"7:30 AM"},"class":"reversible"}"""

        run(screen, reachPlan(reach(shown("7:30 AM"))))

        val request = repair.requests.single()
        assertEquals(FailureReason.DELEGATED, request.cause)
        assertEquals(reach(shown("7:30 AM")), request.step)
        assertEquals(emptyList(), request.tried)
        assertEquals(listOf("tap 1"), screen.actions)
        assertEquals(listOf(1), repairs())
        assertEquals(RunOutcome.Done, events.outcome)
        assertTrue(RunEvent.StepDone(1) in events.events)
        assertTrue(RunEvent.ScreenAction(1, StepRepair.REACH_ACTIVITY) in events.events)
    }

    @Test
    fun `an agent step that reaches only its own goal sends the reach step back to the agent with that step in tried`() {
        val screen = FakeScreen(screenOf(item(1, "Add alarm")))
        screen.onAction = {
            if (it == "tap 1") screen.change(screenOf(item(2, "7"), item(3, "Save")))
            if (it == "tap 3") screen.change(screenOf(item(4, "7:30 AM")))
        }
        repair.answers += """{"do":"tap","at":1,"goal":{"shown":"Save"},"class":"reversible"}"""
        repair.answers += """{"do":"tap","at":"Save","goal":{"shown":"7:30 AM"},"class":"reversible"}"""

        run(screen, reachPlan(reach(shown("7:30 AM"))))

        assertEquals(2, repair.requests.size)
        assertEquals(FailureReason.DELEGATED, repair.requests.last().cause)
        assertEquals(listOf(StepResult.Done), repair.requests.last().tried.map { assertIs<RepairTry.Ran>(it).result })
        assertEquals(listOf("tap 1", "tap 3"), screen.actions)
        assertEquals(RunOutcome.Done, events.outcome)
    }

    @Test
    fun `done from the agent never completes a reach step and goes back as a rejected answer`() {
        val screen = FakeScreen(screenOf(item(1, "Add alarm")))
        screen.onAction = { if (it == "tap 1") screen.change(screenOf(item(2, "Save"))) }
        repair.answers += """{"do":"tap","at":1,"goal":{"shown":"Save"},"class":"reversible"}"""
        repair.answers += """{"do":"done"}"""
        repair.answers += """{"do":"escalate","why":"no_way"}"""

        run(screen, reachPlan(reach(shown("7:30 AM"))))

        assertEquals(3, repair.requests.size)
        val rejected = assertIs<RepairTry.Rejected>(repair.requests.last().tried.last())
        assertEquals(listOf(RepairSchema.STEP + CheckText.REACH_DONE), rejected.errors)
        val failed = assertIs<RunOutcome.Failed>(events.outcome)
        assertEquals(FailureReason.DELEGATED, failed.reason)
        assertEquals(EscalationKind.ESCALATED, failed.escalation?.kind)
        assertTrue(RunEvent.StepDone(1) !in events.events)
    }

    @Test
    fun `a reach step has the larger reach budget and ends as no budget when the budget is spent`() {
        val screen = FakeScreen(screenOf(item(1, "Add alarm")))
        repeat(StepRepair.REACH_PER_STEP) { repair.answers += """{"do":"read_rows"}""" }

        run(screen, reachPlan(reach(shown("7:30 AM"))))

        assertTrue(StepRepair.REACH_PER_STEP > StepRepair.PER_STEP)
        assertEquals(StepRepair.REACH_PER_STEP, repair.requests.size)
        val failed = assertIs<RunOutcome.Failed>(events.outcome)
        assertEquals(FailureReason.DELEGATED, failed.reason)
        assertEquals(EscalationKind.NO_BUDGET, failed.escalation?.kind)
        assertEquals(emptyList(), screen.actions)
    }

    @Test
    fun `an escalation from the agent ends the reach step with its cause`() {
        val screen = FakeScreen(screenOf(item(1, "Sign in")))
        repair.answers += """{"do":"escalate","why":"blocked"}"""

        run(screen, reachPlan(reach(shown("7:30 AM"))))

        val failed = assertIs<RunOutcome.Failed>(events.outcome)
        assertEquals(1, failed.index)
        assertEquals(FailureReason.DELEGATED, failed.reason)
        assertEquals(Escalation(EscalationKind.ESCALATED, Cause.BLOCKED, emptyList()), failed.escalation)
        assertEquals(emptyList(), screen.actions)
    }

    @Test
    fun `a reach step without the agent fails as delegated and acts on nothing`() {
        val screen = FakeScreen(screenOf(item(1, "Add alarm")))

        run(screen, reachPlan(reach(shown("7:30 AM"))), repairer = null)

        val failed = assertIs<RunOutcome.Failed>(events.outcome)
        assertEquals(FailureReason.DELEGATED, failed.reason)
        assertNull(failed.escalation)
        assertEquals(emptyList(), screen.actions)
    }

    @Test
    fun `the agent writes no step above the class of the reach step, also when a later step on the screen has a higher class`() {
        val screen = FakeScreen(screenOf(item(1, "Add alarm"), item(2, "Delete")))
        repair.answers += """{"do":"tap","at":"Add alarm","goal":{"shown":"Ringtone"},"class":"reversible"}"""
        repair.answers += """{"do":"tap","at":"Delete","goal":{"gone":"Delete"},"class":"irreversible"}"""
        repair.answers += """{"do":"escalate","why":"unsafe"}"""

        run(screen, reachPlan(reach(shown("Ringtone"), StepClass.READ), tap("Save", shown("Saved"), StepClass.REVERSIBLE)))

        val tried = repair.requests.last().tried.map { assertIs<RepairTry.Rejected>(it).errors.single() }
        assertEquals(List(2) { RepairSchema.STEP + "." + Key.CLASS + CheckText.ABOVE_CEILING + StepClass.READ.wire + "." }, tried)
        assertEquals(emptyList(), screen.actions)
        assertEquals(Cause.UNSAFE, assertIs<RunOutcome.Failed>(events.outcome).escalation?.cause)
    }

    private companion object {
        const val GOAL = "Set an alarm for 7:15 AM"
    }

    @Test
    fun `ride replay rejects stale evidence and allows a new review after the rating dialog closes`() {
        val uber = PackageName("com.ubercab")
        val home = Screen(uber, listOf(item(4, "Where to? Schedule a Ride Later"),
            item(5, "Where to? Schedule a Ride Later"), item(16, "Where to?").copy(role = Role.TXT, flags = emptySet()),
            item(20, "Services")))
        val screen = FakeScreen(home.copy(elements = home.elements + item(30, "Rate your trip") + item(31, "Skip")))
        screen.onAction = {
            when (it) {
                "tap 31" -> screen.change(home)
                "tap 16" -> screen.change(Screen(uber, listOf(item(32, "Destination field"))))
            }
        }
        repair.supervision = true
        repair.answers += """{"do":"tap","at":1,"goal":{"shown":"Where to?"},"class":"read"}"""
        repair.answers += """{"do":"tap","at":6,"goal":{"gone":"Rate your trip"},"class":"read"}"""
        repair.answers.addLast(null)
        repair.answers += """{"do":"tap","at":3,"goal":{"gone":"Services"},"class":"read"}"""
        run(screen, Plan(Language.REACH_VERSION, listOf(Step.Open(uber), reach(shown("Destination field")))))
        assertEquals(listOf(false, true, false, true), repair.requests.map { it.supervise })
        assertEquals(2, screen.frameCount)
        assertEquals(2, events.events.count { it == RunEvent.ScreenAction(1, StepRepair.SUPERVISION) })
        assertEquals(listOf("tap 31", "tap 16"), screen.actions)
        assertEquals(0, events.frames.first().index)
        assertEquals(listOf(31, 16), events.frames.mapNotNull { it.target?.first()?.toInt() })
        assertEquals(RunOutcome.Done, events.outcome)
    }

    @Test
    fun `a new dialog replaces a numbered target while the model is deciding`() {
        val screen = FakeScreen(screenOf(item(1, "Search")))
        repair.hold = true
        run(screen, reachPlan(reach(shown("Results"))))
        screen.screen = screenOf(item(2, "Pay"), item(3, "Later"))
        screen.onAction = { screen.change(screenOf(item(4, "Results"))) }
        repair.hold = false
        repair.answers += """{"do":"tap","at":2,"goal":{"gone":"Later"},"class":"read"}"""
        requireNotNull(repair.answer)(JsonText.read("""{"do":"tap","at":1,"goal":{"shown":"Results"},"class":"read"}"""))
        serial.drain()
        assertEquals(listOf("tap 3"), screen.actions)
        assertTrue("Later" in repair.requests.last().screen)
        assertEquals(RunOutcome.Done, events.outcome)
    }

    @Test
    fun `the supervisor discards a screenshot of a dialog that closed during capture`() {
        val screen = FakeScreen(screenOf(item(1, "Rate your trip")))
        screen.beforeFrame = { screen.screen = screenOf(item(2, "Search")) }
        screen.onAction = { screen.change(screenOf(item(3, "Results"))) }
        repair.supervision = true
        repair.answers.addLast(null)
        repair.answers += """{"do":"tap","at":1,"goal":{"shown":"Results"},"class":"read"}"""
        run(screen, reachPlan(reach(shown("Results"))))
        assertEquals(2, screen.frameCount)
        assertEquals(listOf(false, true), repair.requests.map { it.supervise })
        assertTrue("Search" in repair.requests.last().screen)
        assertEquals(listOf("tap 2"), screen.actions)
        assertEquals(RunOutcome.Done, events.outcome)
    }

    private fun searchPlan(): Plan {
        val plan = reachPlan(reach(shown("dress shoes")))
        return plan.copy(graph = plan.graph.copy(nodes = plan.graph.nodes.mapIndexed { index, node ->
            if (index == 1) node.copy(id = "app_search") else node
        }))
    }

    @Test
    fun `search follows the observed field then submits once and verifies the list without inference`() {
        val screen = FakeScreen(screenOf(item(1, "Search")))
        val field = Element(2, Role.EDIT, setOf(Flag.FOCUSED), hint = "Search")
        screen.onAction = { action -> when (action) {
            "tap 1" -> screen.change(screenOf(field))
            "type 2 dress shoes" -> screen.change(screenOf(field.copy(text = "dress shoes"), item(3, "dress shoes")))
            "search" -> screen.change(screenOf(item(4, "dress shoes"), item(5, "Filters"), item(6, "List").copy(flags = setOf(Flag.SCROLL))))
        } }
        run(screen, searchPlan())
        assertEquals(listOf("tap 1", "type 2 dress shoes", "search"), screen.actions)
        assertEquals(RunOutcome.Done, events.outcome)
        assertTrue(repair.requests.isEmpty())
    }

    @Test
    fun `a result control that counts its active filters proves the search`() {
        for (control in listOf("Filtros (2)", "Filtrar (1)", "Filters (12)", "Sort by (1)")) {
            val screen = FakeScreen(screenOf(item(1, "Buscar")))
            val field = Element(2, Role.EDIT, setOf(Flag.FOCUSED), hint = "Buscar en Mercado Libre")
            screen.onAction = { action -> when (action) {
                "tap 1" -> screen.change(screenOf(field))
                "type 2 dress shoes" -> screen.change(screenOf(field.copy(text = "dress shoes")))
                "search" -> screen.change(screenOf(item(4, "dress shoes"), item(5, control), item(6, "List").copy(flags = setOf(Flag.SCROLL))))
            } }
            run(screen, searchPlan())
            assertEquals(RunOutcome.Done, events.outcome, control)
        }
    }

    @Test
    fun `a row that only starts with a filter word proves no search`() {
        val screen = FakeScreen(screenOf(item(1, "dress shoes"), item(2, "Filters for water"), item(3, "Filtros (2) de aire"),
            item(4, "List").copy(flags = setOf(Flag.SCROLL))))
        run(screen, searchPlan(), repairer = null)
        expire()
        assertIs<RunOutcome.Failed>(events.outcome)
    }

    @Test
    fun `suggestions and unrelated filters never prove submission or cause a second submit`() {
        val field = Element(2, Role.EDIT, setOf(Flag.FOCUSED), text = "dress shoes", hint = "Search")
        val screen = FakeScreen(screenOf(field, item(3, "dress shoes"), item(4, "Filters"), item(5, "List").copy(flags = setOf(Flag.SCROLL))))
        run(screen, searchPlan())
        expire()
        assertEquals(listOf("search"), screen.actions)
        assertIs<RunOutcome.Failed>(events.outcome)
        assertTrue(repair.requests.isEmpty())
    }

    @Test
    fun `a focused message field with the query is never a search field`() {
        val field = Element(2, Role.EDIT, setOf(Flag.FOCUSED), text = "dress shoes", hint = "Message")
        val screen = FakeScreen(screenOf(field))
        run(screen, searchPlan(), repairer = null)
        assertTrue(screen.actions.isEmpty())
        assertIs<RunOutcome.Failed>(events.outcome)
    }
}
