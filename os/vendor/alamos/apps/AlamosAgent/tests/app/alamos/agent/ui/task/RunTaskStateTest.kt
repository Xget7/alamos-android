package app.alamos.agent.ui.task

import app.alamos.agent.domain.command.At
import app.alamos.agent.domain.command.Element
import app.alamos.agent.domain.command.Flag
import app.alamos.agent.domain.command.Label
import app.alamos.agent.domain.command.Language
import app.alamos.agent.domain.command.MatchSide
import app.alamos.agent.domain.command.PackageName
import app.alamos.agent.domain.command.Plan
import app.alamos.agent.domain.command.PlanGraph
import app.alamos.agent.domain.command.ScreenName
import app.alamos.agent.domain.executor.StepFrame
import app.alamos.agent.domain.executor.StepResult
import app.alamos.agent.domain.command.Role
import app.alamos.agent.domain.command.Step
import app.alamos.agent.domain.command.StepClass
import app.alamos.agent.domain.command.StepNode
import app.alamos.agent.domain.command.WrittenGoal
import app.alamos.agent.domain.executor.FailureReason
import app.alamos.agent.domain.executor.MatchCount
import app.alamos.agent.domain.executor.RunOutcome
import app.alamos.agent.domain.executor.RunProgress
import app.alamos.agent.domain.executor.StepRepair
import app.alamos.agent.domain.function.FunctionOutcome
import app.alamos.agent.domain.executor.Escalation
import app.alamos.agent.domain.executor.EscalationKind
import app.alamos.agent.domain.executor.RepairTry
import app.alamos.agent.domain.command.Cause
import app.alamos.task.Action
import app.alamos.task.Message
import app.alamos.task.SummaryResult
import app.alamos.task.TaskStatus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RunTaskStateTest {
    private val settings = PackageName("com.android.settings")
    private val messages = PackageName("com.google.android.apps.messaging")
    private val thread = listOf(Message(fromUser = true, text = "Turn airplane mode on and off"))
    private val states = RunTaskState(testRunStrings) {
        when (it) {
            settings -> "Settings"
            messages -> "Messages"
            else -> it.name
        }
    }

    private fun named(text: String) = At.Named(Label(text))

    private fun tap(label: String, goal: WrittenGoal = WrittenGoal.Shown(Label(label))) =
        Step.Tap(named(label), goal, StepClass.REVERSIBLE)

    private val plan = Plan(
        Language.FIRST_VERSION,
        listOf(
            Step.Open(settings),
            tap("Network & internet"),
            Step.Type(named("Search"), "secret words"),
        ),
    )

    private fun state(progress: RunProgress, of: Plan = plan) = states.of("Airplane mode", thread, of, progress)

    private fun ended(vararg steps: Step, reached: Int = steps.size, outcome: RunOutcome = RunOutcome.Done) =
        state(RunProgress(reached, outcome), Plan(Language.FIRST_VERSION, steps.toList()))

    @Test
    fun `parallel screen progress keeps out of order evidence with its action and app`() {
        val a = ScreenName("a")
        val b = ScreenName("b")
        val graph = PlanGraph(listOf(a, b, a, b).map { StepNode(screen = it) })
        val two = Plan(Language.FIRST_VERSION, listOf(Step.Open(settings), Step.Open(messages), tap("Wi-Fi"), tap("Send")), graph)
        val failed = StepFrame("run", 2, 1, StepResult.Failed(FailureReason.TIMEOUT), null)
        val opened = StepFrame("run", 1, 0, StepResult.Done, byteArrayOf(1))
        val progress = RunProgress(2, null, stepFrames = listOf(failed, opened), active = setOf(2, 3))
        val task = state(progress, two)
        val screens = task.screens
        assertEquals(listOf(app.alamos.task.StepMark.DONE, app.alamos.task.StepMark.FAILED,
            app.alamos.task.StepMark.CURRENT, app.alamos.task.StepMark.CURRENT), (0..3).map(task.observedSteps::get))
        assertEquals(listOf("Settings", "Messages"), screens.map { it.app })
        assertEquals(listOf("Select Wi-Fi", "Select Send"), screens.map { it.active })
        assertEquals(listOf(1, 2), screens.map { it.last?.number })
        assertEquals(TaskStatus.INCOMPLETE, screens.last().last?.outcome)
        assertEquals(null, screens.last().last?.image)
        assertEquals(listOf(null, null), state(progress.copy(outcome = RunOutcome.Stopped), two).screens.map { it.active })
        assertEquals(emptyList(), state(RunProgress.START).screens)
    }

    @Test
    fun `an unverified label is a target and a timeout never claims it was absent`() {
        val plan = Plan(Language.REACH_VERSION, listOf(Step.Open(settings), Step.Reach(WrittenGoal.Shown(Label("Display")), StepClass.READ)))
        val failed = state(RunProgress(1, RunOutcome.Failed(1, FailureReason.TIMEOUT)), plan)
        assertEquals("Find “Display”", failed.steps[1].text)
        assertEquals("I could not confirm “Display” in Settings. Check the spelling or open the right screen and try again.", failed.step)
        val history = listOf(RepairTry.Ran(tap("Dismiss"), StepResult.Done))
        val timeout = RunOutcome.Failed(1, FailureReason.TIMEOUT, Escalation(EscalationKind.FAILED, null, history))
        assertEquals(failed.step, state(RunProgress(1, timeout, screenActions = mapOf(1 to StepRepair.REACH_ACTIVITY)), plan).step)
        val blocked = RunOutcome.Failed(1, FailureReason.TIMEOUT, Escalation(EscalationKind.ESCALATED, Cause.BLOCKED, history))
        assertTrue(state(RunProgress(1, blocked), plan).step.contains("Only you can clear it"))
    }

    @Test
    fun `a step repair shows as an Executor activity row in the app of the step`() {
        val state = state(RunProgress(reached = 1, outcome = null, screenActions = mapOf(1 to StepRepair.ACTIVITY)))

        assertEquals("Executor is repairing the step in Settings", state.step)
    }

    @Test
    fun `a peek look shows as an Executor activity row that changes nothing`() {
        val state = state(RunProgress(reached = 1, outcome = null, screenActions = mapOf(1 to StepRepair.PREVIEW_ACTIVITY)))

        assertEquals("Executor is looking at the screens in Settings", state.step)
    }

    @Test
    fun `a reach step names its result, shows the agent at work and has a plain cause when it fails`() {
        val reach = Plan(Language.REACH_VERSION, listOf(Step.Open(settings), Step.Reach(WrittenGoal.On(Label("Wi-Fi")), StepClass.REVERSIBLE)))

        assertEquals("Find the steps to this result: Wi-Fi is on.", state(RunProgress.START, reach).steps[1].text)
        assertEquals(
            "Executor is finding the steps in Settings",
            state(RunProgress(reached = 1, outcome = null, screenActions = mapOf(1 to StepRepair.REACH_ACTIVITY)), reach).step,
        )
        assertEquals(
            "Alamos did not find the steps to this result.",
            state(RunProgress(reached = 1, outcome = RunOutcome.Failed(1, FailureReason.DELEGATED)), reach).step,
        )
    }

    @Test
    fun `a running plan lists each step under its app and names the current one`() {
        val state = state(RunProgress(reached = 1, outcome = null))

        assertEquals(TaskStatus.RUNNING, state.status)
        assertEquals(1, state.reached)
        assertEquals("Select Network & internet", state.step)
        assertEquals(
            listOf("Settings" to "Open Settings", "Settings" to "Select Network & internet", "Settings" to "Enter text in Search"),
            state.steps.map { it.app to it.text },
        )
        assertEquals(thread, state.thread)
        assertEquals("Airplane mode", state.title)
    }

    @Test
    fun `each step shows the app of the last open before it`() {
        val two = Plan(Language.FIRST_VERSION, listOf(Step.Open(settings), tap("Wi-Fi"), Step.Open(messages), tap("Start chat")))

        assertEquals(
            listOf("Settings", "Settings", "Messages", "Messages"),
            state(RunProgress.START, two).steps.map { it.app },
        )
    }

    @Test
    fun `a failed step gives an incomplete task that points to the step and names only the cause`() {
        val state = state(RunProgress(reached = 1, outcome = RunOutcome.Failed(1, FailureReason.TIMEOUT)))

        assertEquals(TaskStatus.INCOMPLETE, state.status)
        assertEquals(1, state.reached)
        assertEquals("The expected result did not show." to null, state.step to state.result)
    }

    @Test
    fun `an escalation names the failure, the count of repair steps and why the executor stopped in one plain line`() {
        val tried = listOf(
            RepairTry.Ran(tap("Display"), StepResult.Failed(FailureReason.TIMEOUT)),
            RepairTry.Rejected(null, listOf("step: unknown key")),
        )
        fun line(escalation: Escalation) =
            state(RunProgress(reached = 1, outcome = RunOutcome.Failed(1, FailureReason.NOT_FOUND, escalation))).step

        assertEquals(
            "The control is not on the screen. Repair steps tried: 2. The executor found no step on this screen that moves toward the goal.",
            line(Escalation(EscalationKind.ESCALATED, Cause.NO_WAY, tried)),
        )
        assertEquals(
            "The control is not on the screen. Repair steps tried: 2. A sign-in, a password, a permission or a payment screen covers the app. Only you can clear it.",
            line(Escalation(EscalationKind.ESCALATED, Cause.BLOCKED, tried)),
        )
        assertEquals(
            "The control is not on the screen. Repair steps tried: 2. No repair step reached the goal.",
            line(Escalation(EscalationKind.NO_BUDGET, null, tried)),
        )
        assertEquals(
            "The control is not on the screen. The executor was not available to repair the step.",
            line(Escalation(EscalationKind.UNAVAILABLE, null, emptyList())),
        )
    }

    @Test
    fun `a lost app and a step that cannot be undone each have a plain cause`() {
        val lost = state(RunProgress(reached = 1, outcome = RunOutcome.Failed(1, FailureReason.APP_LOST)))
        val confirm = state(RunProgress(reached = 1, outcome = RunOutcome.Failed(1, FailureReason.NEEDS_CONFIRMATION)))

        assertEquals("Another app came to the front.", lost.step)
        assertEquals("This step cannot be undone. Alamos stopped before it.", confirm.step)
    }

    @Test
    fun `a sign-in and a system request are causes of an incomplete task`() {
        val signIn = state(RunProgress(1, RunOutcome.Failed(1, FailureReason.SIGN_IN_NEEDED)))
        val request = state(RunProgress(1, RunOutcome.Failed(1, FailureReason.SYSTEM_REQUEST)))

        assertEquals(TaskStatus.INCOMPLETE to "The app protected this screen. Open the app to check what it needs.", signIn.status to signIn.step)
        assertEquals(TaskStatus.INCOMPLETE to "The app shows a system request that Alamos cannot answer.", request.status to request.step)
        assertEquals(emptyList(), signIn.actions)
    }

    @Test
    fun `a finished task gives the goal of its last step as a summary, not as the step`() {
        val plan = Plan(Language.FIRST_VERSION, listOf(
            Step.Open(settings),
            tap("Use Data Saver", WrittenGoal.On(Label("Use Data Saver"))),
        ))
        val request = "Turn on Data Saver in Android Settings and verify the switch is on."
        val title = states.planTitle(states.requestTitle(request), plan)
        val done = states.of(title, listOf(Message(true, request)), plan, RunProgress(2, RunOutcome.Done))

        assertEquals(TaskStatus.DONE to "", done.status to done.step)
        assertEquals(SummaryResult("Use Data Saver is on."), done.result)
        assertEquals("Turn on Data Saver", done.title)
        assertEquals(request, done.thread.single().text)
    }

    @Test
    fun `a finished match run gives the count of matched rows, and the match steps read as plain sentences`() {
        val plan = Plan(Language.CURRENT_VERSION, listOf(
            Step.Open(settings),
            Step.ReadRows,
            Step.Open(messages),
            Step.ReadImages,
            Step.EachMatch,
            Step.TapMatch(MatchSide.ROW, WrittenGoal.Shown(Label("Attach receipt")), StepClass.READ),
            Step.TapMatch(MatchSide.IMAGE, WrittenGoal.Gone(Label("Select a receipt")), StepClass.READ),
        ))

        val matched = state(RunProgress(7, RunOutcome.Done, matches = MatchCount(5, 4)), plan)

        assertEquals(SummaryResult("4 of 5 matched, 1 pending, no receipt."), matched.result)
        assertEquals(
            listOf(
                "Settings" to "Open Settings",
                "Settings" to "Read the rows",
                "Messages" to "Open Messages",
                "Messages" to "Read the pictures",
                "Messages" to "Do the next steps for each match",
                "Messages" to "Select the matched row",
                "Messages" to "Select the matched picture",
            ),
            matched.steps.map { it.app to it.text },
        )
    }

    @Test
    fun `a call step names the app of its function, and its run sums up as a complete function`() {
        val plan = Plan(
            Language.CALL_VERSION,
            listOf(Step.Call(messages, "saveNote", mapOf("text" to "Buy milk"), StepClass.REVERSIBLE)),
            PlanGraph(listOf(StepNode("save", null, purpose = "Save the note"))),
            "Save a note",
        )

        val done = state(RunProgress(1, RunOutcome.Done), plan)

        assertEquals(listOf("Messages" to "Use a function of Messages"), done.steps.map { it.app to it.text })
        assertEquals(SummaryResult("The function of Messages is complete."), done.result)
        assertFalse(done.worksOnScreen)
        assertTrue(state(RunProgress(0, null)).worksOnScreen)
    }

    @Test
    fun `a task is on the main screen after a function that shows its app returned, and while the user has an app`() {
        fun call(shows: Boolean) = Plan(
            Language.CALL_VERSION,
            listOf(Step.Call(messages, "startCall", emptyMap(), StepClass.IRREVERSIBLE, shows)),
            PlanGraph(listOf(StepNode("call", null, purpose = "Start the call"))),
            "Start a call",
        )
        val returned = mapOf(0 to FunctionOutcome.Returned("{}"))

        assertTrue(state(RunProgress(1, null, calls = returned), call(shows = true)).onMainScreen)
        assertTrue(state(RunProgress(1, RunOutcome.Done, calls = returned), call(shows = true)).onMainScreen)
        assertFalse(state(RunProgress(0, null), call(shows = true)).onMainScreen)
        assertFalse(state(RunProgress(0, null, calls = mapOf(0 to FunctionOutcome.Failed(1, null))), call(shows = true)).onMainScreen)
        assertFalse(state(RunProgress(1, null, calls = returned), call(shows = false)).onMainScreen)
        assertFalse(state(RunProgress(0, null)).onMainScreen)
    }

    @Test
    fun `a task is on the main screen after its show step gave the app to the user, and a stored task is not`() {
        val shows = Plan(
            Language.SHOW_VERSION,
            listOf(Step.Open(settings), Step.Show),
            PlanGraph(listOf(StepNode("launch", purpose = "Open Settings"), StepNode("give", after = setOf(0), purpose = "Show Settings"))),
            "Show Settings",
        )

        assertTrue(state(RunProgress(2, null, shown = true), shows).onMainScreen)
        assertTrue(state(RunProgress(2, RunOutcome.Done, shown = true), shows).onMainScreen)
        assertFalse(state(RunProgress(1, null), shows).onMainScreen)
        assertFalse(state(RunProgress(2, RunOutcome.Done), shows).onMainScreen)
        assertEquals(listOf("Open Settings", "Show the app on your screen"), state(RunProgress(1, null), shows).steps.map { it.text })
    }

    @Test
    fun `a stopped task sums up the last confirmed step, or says that no step was confirmed`() {
        val steps = arrayOf(Step.Open(settings), tap("Data Saver"), tap("Back", WrittenGoal.Gone(Label("Data Saver"))))

        val stopped = ended(*steps, reached = 2, outcome = RunOutcome.Stopped)
        val early = ended(*steps, reached = 0, outcome = RunOutcome.Stopped)

        assertEquals(TaskStatus.STOPPED to "", stopped.status to stopped.step)
        assertEquals(SummaryResult("Data Saver is on the screen."), stopped.result)
        assertEquals(SummaryResult("Alamos stopped before the first step."), early.result)
    }

    @Test
    fun `each goal kind reads as one plain sentence`() {
        assertEquals(SummaryResult("Settings is open."), ended(Step.Open(settings)).result)
        assertEquals(SummaryResult("Use Data Saver is off."), ended(tap("Use Data Saver", WrittenGoal.Off(Label("Use Data Saver")))).result)
        assertEquals(SummaryResult("Data Saver is no longer on the screen."), ended(tap("Back", WrittenGoal.Gone(Label("Data Saver")))).result)
        assertEquals(SummaryResult("Search is on the screen."), ended(tap("Search")).result)
        assertEquals(SummaryResult("Messages is open."), ended(tap("Open Messages", WrittenGoal.App(messages))).result)
        assertEquals(SummaryResult("Search has the new text."), ended(Step.Type(named("Search"), "secret words")).result)
    }

    @Test
    fun `typed text never shows, and a target with no label is a control`() {
        val image = Element(4, Role.IMG, setOf(Flag.TAP))
        val field = Element(5, Role.EDIT, setOf(Flag.TAP))
        val unnamed = Plan(
            Language.FIRST_VERSION,
            listOf(Step.Tap(At.Number(1, image), WrittenGoal.Shown(Label("Wi-Fi")), StepClass.READ), Step.Type(At.Number(2, field), "secret words")),
        )

        assertEquals(listOf("Select a control", "Enter text"), state(RunProgress.START, unnamed).steps.map { it.text })
        assertEquals(SummaryResult("The field has the new text."), state(RunProgress(2, RunOutcome.Done), unnamed).result)
        assertFalse(state(RunProgress(reached = 2, outcome = null)).toString().contains("secret words"))
        assertFalse(state(RunProgress(reached = 3, outcome = RunOutcome.Done)).toString().contains("secret words"))
    }

    @Test
    fun `a numbered target takes the label of its element`() {
        val wifi = Element(2, Role.ITEM, setOf(Flag.TAP), text = "Wi-Fi")
        val numbered = Plan(Language.FIRST_VERSION, listOf(Step.Tap(At.Number(1, wifi), WrittenGoal.Shown(Label("Saved")), StepClass.READ)))

        assertEquals("Select Wi-Fi", state(RunProgress.START, numbered).step)
    }

    @Test
    fun `history starts at zero and separates the selected control from the result`() {
        val frames = listOf(
            StepFrame("run", 1, 0, StepResult.Done, byteArrayOf(1)),
            StepFrame("run", 2, 1, StepResult.Done, byteArrayOf(3), target = byteArrayOf(2)),
            StepFrame("run", 2, 1, StepResult.Failed(FailureReason.TIMEOUT), byteArrayOf(4)),
        )
        val task = state(RunProgress(1, null, stepFrames = frames, screenActions = mapOf(1 to StepRepair.SUPERVISION)))
        assertEquals("Claude is reviewing the step in Settings", task.step)
        assertEquals(listOf(0, 1, 2, 3), task.snapshots.map { it.number })
        assertEquals(listOf(1, 2, 3, 4), task.snapshots.map { it.image!!.first().toInt() })
        assertEquals("Selected control before tap", task.snapshots[1].status)
    }

    @Test
    fun `a past step keeps its number and its picture when the oldest pictures go`() {
        fun frame(number: Int) = StepFrame(
            "run", number, 1, StepResult.Done, ByteArray(HALF_MB) { number.toByte() }, ByteArray(HALF_MB) { (-number).toByte() },
        )
        val four = (1..4).fold(RunProgress.START) { progress, number -> progress.withFrame(frame(number)) }
        val selected = state(four).snapshots[5]
        assertEquals(3, selected.image!!.first().toInt())

        val later = state(four.withFrame(frame(5))).snapshots

        assertEquals(3, later.single { it.number == selected.number }.image!!.first().toInt())
        assertEquals((0..9).toList(), later.map { it.number })
        assertEquals(null, later.first().image)
    }

    private companion object {
        const val HALF_MB = 512 * 1024
    }
}
