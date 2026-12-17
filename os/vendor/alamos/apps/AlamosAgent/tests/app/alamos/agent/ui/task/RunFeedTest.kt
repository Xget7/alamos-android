package app.alamos.agent.ui.task

import app.alamos.agent.domain.agent.AgentMessage
import app.alamos.agent.domain.agent.AgentSession
import app.alamos.agent.domain.agent.MemoryAgentSessions
import app.alamos.agent.domain.agent.AgentTask
import app.alamos.agent.domain.agent.AgentTurns
import app.alamos.agent.domain.agent.TaskEnd
import app.alamos.agent.domain.agent.TaskPort
import app.alamos.agent.domain.agent.ToolName
import app.alamos.agent.domain.agent.ToolCall
import app.alamos.agent.domain.agent.TurnEnd
import app.alamos.agent.domain.agent.TurnEvent
import app.alamos.agent.domain.command.At
import app.alamos.agent.domain.command.Element
import app.alamos.agent.domain.command.Flag
import app.alamos.agent.domain.command.Label
import app.alamos.agent.domain.command.Language
import app.alamos.agent.domain.command.PackageName
import app.alamos.agent.domain.command.Plan
import app.alamos.agent.domain.function.FunctionOutcome
import app.alamos.agent.domain.command.StepNode
import app.alamos.agent.domain.command.PlanGraph
import app.alamos.agent.domain.command.Role
import app.alamos.agent.domain.command.Screen
import app.alamos.agent.domain.command.ScrollDirection
import app.alamos.agent.domain.command.Step
import app.alamos.agent.domain.command.StepClass
import app.alamos.agent.domain.command.WrittenGoal
import app.alamos.agent.domain.command.PlanCheck
import app.alamos.agent.domain.command.PlanCheckResult
import app.alamos.agent.domain.executor.ActionResult
import app.alamos.agent.domain.executor.DecisionCall
import app.alamos.agent.domain.executor.Deadline
import app.alamos.agent.domain.executor.ScreenDecision
import app.alamos.agent.domain.json.JsonText
import app.alamos.agent.domain.executor.NoTestTimers
import app.alamos.agent.domain.executor.FailureReason
import app.alamos.agent.domain.executor.HiddenScreen
import app.alamos.agent.domain.executor.HiddenScreens
import app.alamos.agent.domain.executor.ScreenEvent
import app.alamos.agent.domain.executor.OpenListener
import app.alamos.agent.domain.executor.PlanOpener
import app.alamos.agent.domain.executor.MemoryPendingTransfers
import app.alamos.agent.domain.executor.PlanRunner
import app.alamos.agent.domain.executor.RunOutcome
import app.alamos.agent.domain.executor.Watch
import app.alamos.agent.domain.orchestrator.CheckResult
import app.alamos.agent.domain.orchestrator.InputSource
import app.alamos.agent.domain.orchestrator.MemoryTaskLedger
import app.alamos.agent.domain.orchestrator.ResultCheck
import app.alamos.agent.domain.orchestrator.PlannedRun
import app.alamos.agent.domain.orchestrator.RequestId
import app.alamos.agent.domain.orchestrator.TaskIntent
import app.alamos.agent.domain.orchestrator.TaskLedger
import app.alamos.agent.domain.orchestrator.TaskFacts
import app.alamos.agent.domain.orchestrator.TaskPresentation
import app.alamos.agent.domain.orchestrator.TaskRecord
import app.alamos.agent.domain.orchestrator.TaskTurn
import app.alamos.agent.domain.orchestrator.TurnRecord
import app.alamos.agent.domain.orchestrator.TurnState
import app.alamos.agent.domain.orchestrator.UserRequest
import app.alamos.agent.domain.planner.read.Planning
import app.alamos.task.ChatEntry
import app.alamos.task.Message
import app.alamos.task.ReadReceipt
import app.alamos.task.SummaryResult
import app.alamos.task.TaskEntry
import app.alamos.task.TaskState
import app.alamos.task.TaskStatus
import app.alamos.agent.domain.command.ResultKind
import app.alamos.agent.domain.executor.Preview
import java.util.concurrent.Executor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RunFeedTest {
    private val settings = PackageName("com.android.settings")

    private class QueueExecutor : Executor {
        private val tasks = ArrayDeque<Runnable>()
        override fun execute(command: Runnable) {
            tasks.addLast(command)
        }

        fun drain() {
            while (tasks.isNotEmpty()) tasks.removeFirst().run()
        }
    }

    private class StillScreen(private val screen: Screen) : HiddenScreen {
        val actions = mutableListOf<String>()
        var reads = 0
            private set
        override fun watch(changed: (ScreenEvent) -> Unit) = Watch {}
        override fun read(app: PackageName?, done: (Screen?) -> Unit) {
            reads++
            done(screen)
        }
        override fun open(app: PackageName, done: (ActionResult) -> Unit) = done(ActionResult.DONE).also { actions += app.name }
        override fun show(done: (ActionResult) -> Unit) = done(ActionResult.DONE).also { actions += SHOW_MARK }
        override fun tap(element: Element, mayOrderOrPay: Boolean, done: (ActionResult) -> Unit) = done(ActionResult.DONE).also { actions += "tap ${element.label}" + if (mayOrderOrPay) ORDER_MARK else "" }
        override fun scroll(app: PackageName, direction: ScrollDirection, done: (ActionResult) -> Unit) = done(ActionResult.FAILED)

        override fun type(element: Element, text: String, done: (ActionResult) -> Unit) = done(ActionResult.DONE).also { actions += "text $text" }

        override fun decisionFrame(app: PackageName, done: (String?) -> Unit): Deadline {
            done("frame")
            return Deadline {}
        }
    }

    private class HeldOpener : PlanOpener {
        val plans = mutableListOf<Plan>()
        val runs = mutableListOf<String>()
        var listener: OpenListener? = null
        var closed = 0
        override fun open(runId: String, plan: Plan, listener: OpenListener): AutoCloseable {
            plans += plan
            runs += runId
            this.listener = listener
            return AutoCloseable { closed++ }
        }
    }

    private class FakeTurns : AgentTurns {
        var onSend: (UserRequest) -> Unit = {}
        val sent = mutableListOf<UserRequest>()
        var cancels = 0
        var sessions = 0
        lateinit var port: TaskPort
        lateinit var events: (TurnEvent) -> Unit

        override fun send(request: UserRequest) {
            onSend(request)
            sent += request
        }

        override fun cancel() {
            cancels++
        }

        val opened = mutableListOf<String>()
        val started = mutableListOf<String>()

        override fun newSession(id: String) {
            sessions++
            started += id
        }

        override fun openSession(id: String) {
            opened += id
        }
    }

    private val turns = FakeTurns()
    private val serial = QueueExecutor()
    private val main = QueueExecutor()
    private val shown = mutableListOf<String>()
    private val pictures = mutableListOf<Int>()
    private val opener = HeldOpener()
    private lateinit var screen: StillScreen

    private fun runner(at: Screen, decision: ScreenDecision? = null): PlanRunner {
        screen = StillScreen(at)
        return PlanRunner(HiddenScreens { screen }, NoTestTimers, {}, serial, MemoryPendingTransfers(), screenDecision = decision)
    }

    private fun held(ledger: TaskLedger = MemoryTaskLedger("session-test")) =
        build(opener, null, ledger)

    private fun build(
        open: PlanOpener,
        checker: ResultCheck? = null,
        ledger: TaskLedger = MemoryTaskLedger("session-test"),
        session: List<AgentMessage> = emptyList(),
    ) = RunFeed(
        open, RunTaskState(testRunStrings) { "Settings" }, main, checker = checker, ledger = ledger,
        allowAll = { allowAll },
        clock = { now },
        archive = StoredChats(chats, ledger, { it.run() }, { it.run() }),
        agent = { port, listener ->
            turns.port = port
            turns.events = listener
            turns
        },
    ).also { it.load("session-test", ledger.selected(), session) }

    private val chats = MemoryAgentSessions { now }

    private fun saved(id: String, vararg messages: AgentMessage) = AgentSession(id, messages.toList()).also(chats::save)

    private fun listedChats(feed: RunFeed): List<ChatEntry> {
        var listed = emptyList<ChatEntry>()
        feed.chats { listed = it }
        return listed
    }

    private fun listedTasks(feed: RunFeed): List<TaskEntry> {
        var listed = emptyList<TaskEntry>()
        feed.tasks { listed = it }
        return listed
    }

    private fun open(feed: RunFeed, chatId: String): Boolean {
        var opened = false
        feed.open(chatId) { opened = it }
        return opened
    }

    @Test
    fun `the first request of a chat starts the session that has the ID of its task`() {
        val ledger = MemoryTaskLedger("session-test")
        val feed = held(ledger)
        feed.ask(typed("hello", "Hello"))
        assertEquals(listOf(ledger.selected()!!.id), turns.started)
    }

    @Test
    fun `a saved chat opens with its thread, and the next request continues its task and its session`() {
        val ledger = MemoryTaskLedger("session-test")
        val feed = held(ledger)
        feed.observe(::keep)
        val first = typed("hello", "Hello")
        feed.ask(first)
        reply(turns.sent.last(), "Hi!")
        val task = ledger.selected()!!
        saved("ses_${task.id}", AgentMessage.User("Hello"), AgentMessage.Assistant("Hi!", emptyList(), null))
        assertTrue(feed.newChat())
        drain()
        assertNull(states.last())
        assertEquals(listOf(false), listedChats(feed).map { it.current })

        assertTrue(open(feed, "ses_${task.id}"))
        drain()

        assertEquals(listOf(Message(true, "Hello"), Message(false, "Hi!")), states.last()?.thread)
        assertEquals(task.id, states.last()?.taskId)
        assertEquals(listOf("ses_${task.id}"), turns.opened)
        assertEquals(listOf(ChatEntry("ses_${task.id}", "Hello", 1_000, current = true)), listedChats(feed))

        assertTrue(feed.ask(typed("more", "What can you do?", states.last()?.taskId)))
        assertEquals(task.id, turns.sent.last().taskId)
        assertEquals(1, turns.sessions)
        assertEquals(listOf("Hello", "Hi!", "What can you do?"), feed.state!!.thread.filter { it.work == null }.map { it.text })
    }

    @Test
    fun `a chat from before the ID link takes the next request with no new session`() {
        val feed = held()
        feed.observe(::keep)
        saved("ses_old", AgentMessage.User("Open the browser"), AgentMessage.Assistant("I cannot.", emptyList(), null))

        assertTrue(open(feed, "ses_old"))
        drain()
        assertEquals(listOf("Open the browser", "I cannot."), states.last()?.thread?.map { it.text })
        assertNull(states.last()?.taskId)

        assertTrue(feed.ask(typed("again", "Try again")))
        assertEquals("old", turns.sent.last().taskId)
        assertEquals(0, turns.sessions)
        assertEquals(listOf("ses_old"), turns.opened)
        assertEquals(3, feed.state!!.thread.count { it.work == null })
    }

    @Test
    fun `another chat and a new chat each stop the turn that is open`() {
        val feed = held()
        saved("ses_other", AgentMessage.User("Hello"))
        feed.ask(typed("hello", "Open Wi-Fi"))

        assertTrue(open(feed, "ses_other"))
        assertEquals(listOf("ses_other"), turns.opened)
        assertEquals("Hello", feed.state?.thread?.single()?.text)

        feed.ask(typed("again", "Open Bluetooth"))
        assertTrue(feed.newChat())
        assertEquals(1, turns.cancels)
        assertNull(feed.state)
        assertFalse(feed.running)
    }

    @Test
    fun `a chat that is not in the store does not open`() {
        val feed = held()
        assertFalse(open(feed, "ses_none"))
        assertNull(feed.state)
    }

    @Test
    fun `the task list names each task that has a plan, with the state of its run`() {
        val ledger = MemoryTaskLedger("session-test")
        fun turn(state: TurnState, plan: Plan?) = TurnRecord("CHAT:x", "Open Settings now. Please", InputSource.CHAT, 5L, state, plan = plan)
        ledger.save(TaskRecord("done", InputSource.CHAT, 1L, listOf(turn(TurnState.DONE, plan()))))
        ledger.save(TaskRecord("failed", InputSource.CHAT, 1L, listOf(turn(TurnState.FAILED, plan()))))
        ledger.save(TaskRecord("stopped", InputSource.CHAT, 1L, listOf(turn(TurnState.STOPPED, plan()))))
        ledger.save(TaskRecord("cut", InputSource.CHAT, 1L, listOf(turn(TurnState.RUNNING, plan()))))
        ledger.save(TaskRecord("talk", InputSource.CHAT, 1L, listOf(turn(TurnState.DONE, null))))
        val unchecked = turn(TurnState.DONE, plan()).copy(check = CheckResult.Unchecked("No receipt"))
        ledger.save(TaskRecord("unchecked", InputSource.CHAT, 1L, listOf(unchecked)))
        ledger.select(null)
        val feed = held(ledger)

        assertEquals(
            listOf(
                TaskEntry("unchecked", "ses_unchecked", "Open Settings now", TaskStatus.INCOMPLETE, 5L, "No receipt"),
                TaskEntry("cut", "ses_cut", "Open Settings now", TaskStatus.INTERRUPTED, 5L),
                TaskEntry("stopped", "ses_stopped", "Open Settings now", TaskStatus.STOPPED, 5L),
                TaskEntry("failed", "ses_failed", "Open Settings now", TaskStatus.INCOMPLETE, 5L),
                TaskEntry("done", "ses_done", "Open Settings now", TaskStatus.DONE, 5L),
            ),
            listedTasks(feed),
        )
    }

    @Test
    fun `a task from the list opens its conversation`() {
        val ledger = MemoryTaskLedger("session-test")
        ledger.save(TaskRecord("done", InputSource.CHAT, 1L, listOf(TurnRecord("CHAT:x", "Open Settings", InputSource.CHAT, 5L, TurnState.DONE, plan = plan(), reply = "Settings is open."))))
        ledger.select(null)
        val feed = held(ledger)
        feed.observe(::keep)
        var opened = false

        feed.openTask(listedTasks(feed).single()) { opened = it }
        drain()

        assertTrue(opened)
        assertEquals("done", states.last()?.taskId)
        assertEquals(listOf("Open Settings", "Settings is open."), states.last()?.thread?.map { it.text })
        assertEquals(listOf("done"), turns.started)
    }

    private var now = 1_000L
    private var openedClosed = 0
    private var allowAll = false

    private fun feed(
        at: Screen,
        checker: ResultCheck? = null,
        ledger: TaskLedger = MemoryTaskLedger("session-test"),
        decision: ScreenDecision? = null,
    ): RunFeed {
        val runner = runner(at, decision)
        val open = PlanOpener { _, _, listener ->
            main.execute { listener.onOpened(runner) }
            AutoCloseable { openedClosed++ }
        }
        return build(open, checker, ledger)
    }

    private fun record(state: TaskState?) {
        pictures += state?.snapshots?.size ?: 0
        shown += state?.let { "${it.status} ${it.reached}/${it.steps.size} ${it.step}" } ?: "idle"
    }

    private fun drain() {
        repeat(3) {
            serial.drain()
            main.drain()
        }
    }

    private fun plan(vararg goals: String) = Plan(
        Language.FIRST_VERSION,
        listOf(Step.Open(settings)) + goals.map { Step.Tap(At.Named(Label(it)), WrittenGoal.Shown(Label(it)), StepClass.REVERSIBLE) },
    )

    private val thread = listOf(Message(fromUser = true, text = "Open Wi-Fi"))

    @Test
    fun `an observer gets idle, then each state of the run in order on the main executor`() {
        val feed = feed(Screen(settings, listOf(Element(1, Role.ITEM, setOf(Flag.TAP), text = "Wi-Fi"))))
        feed.observe(::record)
        main.drain()

        assertTrue(feed.start("Wi-Fi", thread, plan("Wi-Fi")))
        drain()

        // Each step shows two times: when it works and when its picture comes.
        val working = listOf("RUNNING 0/2 Open Settings", "RUNNING 1/2 Select Wi-Fi").flatMap { listOf(it, it) }
        assertEquals(listOf("idle") + working + listOf("RUNNING 2/2 ", "DONE 2/2 "), shown)
        assertEquals(listOf(0, 1, 1, 2, 2, 2), pictures.drop(1))
    }

    @Test
    fun `a second run waits for the first to end, and stop and clear reach the run and the observers`() {
        val feed = feed(Screen(settings, listOf(Element(1, Role.ITEM, setOf(Flag.TAP), text = "Wi-Fi"))))
        feed.observe(::record)
        assertTrue(feed.start("Saved", thread, plan("Saved networks")))
        drain()
        assertFalse(feed.start("Again", thread, plan("Wi-Fi")))

        feed.stop()
        drain()
        feed.clear()
        drain()

        assertEquals("STOPPED 1/2 ", shown[shown.lastIndex - 1])
        assertEquals("idle", shown.last())
        assertTrue(feed.start("Again", thread, plan("Wi-Fi")))
    }

    @Test
    fun `an observer that comes right after start gets the run, never idle`() {
        val feed = held()

        assertTrue(feed.start("Wi-Fi", thread, plan("Wi-Fi")))
        feed.observe(::record)
        drain()

        assertEquals(listOf("RUNNING 0/2 Open Settings"), shown)
    }

    @Test
    fun `stop while the app opens ends the run stopped, closes the opening and never acts`() {
        val feed = held()
        feed.observe(::record)
        feed.start("Wi-Fi", thread, plan("Wi-Fi"))
        drain()

        feed.stop()
        opener.listener!!.onOpened(runner(Screen(settings, listOf(Element(1, Role.ITEM, setOf(Flag.TAP), text = "Wi-Fi")))))
        drain()

        assertEquals(listOf("idle", "RUNNING 0/2 Open Settings", "STOPPED 0/2 "), shown)
        assertEquals(1, opener.closed)
        assertEquals(emptyList(), screen.actions)
    }

    @Test
    fun `a declined consent ends the run incomplete with the cause, and a new run can start`() {
        val feed = held()
        feed.observe(::record)
        feed.start("Wi-Fi", thread, plan("Wi-Fi"))

        opener.listener!!.onFailed(FailureReason.NOT_ALLOWED)
        drain()

        assertEquals("INCOMPLETE 0/2 You did not allow Alamos to use the app.", shown.last())
        assertEquals(1, opener.closed)
        assertTrue(feed.start("Again", thread, plan("Wi-Fi")))
    }

    @Test
    fun `the opening is closed once when the run ends`() {
        val feed = feed(Screen(settings, listOf(Element(1, Role.ITEM, setOf(Flag.TAP), text = "Wi-Fi"))))
        feed.start("Wi-Fi", thread, plan("Wi-Fi"))
        drain()
        feed.stop()
        drain()

        assertEquals(1, openedClosed)
    }

    @Test
    fun `a session that the system closes during a run ends it incomplete with its cause`() {
        val feed = held()
        feed.observe(::record)
        feed.start("Saved", thread, plan("Saved networks"))
        opener.listener!!.onOpened(runner(Screen(settings, listOf(Element(1, Role.ITEM, setOf(Flag.TAP), text = "Wi-Fi")))))
        drain()

        opener.listener!!.onClosed()
        drain()

        assertEquals("INCOMPLETE 1/2 Alamos lost access to the app.", shown.last())
        assertEquals(1, opener.closed)
        assertFalse(feed.running)
    }

    @Test
    fun `a sign-in on the hidden screen ends the task with its cause, and no state waits for the user`() {
        val feed = held()
        feed.observe(::record)
        feed.observe(::keep)
        feed.start("Saved", thread, plan("Saved networks"))
        opener.listener!!.onOpened(runner(Screen(settings, listOf(Element(1, Role.ITEM, setOf(Flag.TAP), text = "Wi-Fi")))))
        drain()

        opener.listener!!.onBlocked(FailureReason.SIGN_IN_NEEDED)
        drain()

        assertEquals("INCOMPLETE 1/2 The app protected this screen. Open the app to check what it needs.", shown.last())
        assertTrue(states.all { it?.actions.orEmpty().isEmpty() })
        assertEquals(1, opener.closed)
        assertFalse(feed.running)
        assertTrue(feed.start("Again", thread, plan("Wi-Fi")))
    }

    @Test
    fun `a sign-in that shows before the hidden screen is ready ends the task with its cause`() {
        val feed = held()
        feed.observe(::record)
        feed.start("Saved", thread, plan("Saved networks"))
        drain()

        opener.listener!!.onBlocked(FailureReason.SIGN_IN_NEEDED)
        drain()

        assertEquals("INCOMPLETE 0/2 The app protected this screen. Open the app to check what it needs.", shown.last())
        assertEquals(1, opener.closed)
        assertFalse(feed.running)
    }

    @Test
    fun `a system request on the hidden screen ends the task with its cause`() {
        val feed = held()
        feed.observe(::record)
        feed.start("Saved", thread, plan("Saved networks"))
        opener.listener!!.onOpened(runner(Screen(settings, listOf(Element(1, Role.ITEM, setOf(Flag.TAP), text = "Wi-Fi")))))
        drain()

        opener.listener!!.onBlocked(FailureReason.SYSTEM_REQUEST)
        drain()

        assertEquals("INCOMPLETE 1/2 The app shows a system request that Alamos cannot answer.", shown.last())
        assertFalse(feed.running)
    }

    @Test
    fun `a session closed before it opens ends the run incomplete with its cause`() {
        val feed = held()
        feed.observe(::record)
        feed.start("Saved", thread, plan("Saved networks"))

        opener.listener!!.onClosed()
        drain()

        assertEquals("INCOMPLETE 0/2 Alamos lost access to the app.", shown.last())
        assertEquals(1, opener.closed)
    }

    @Test
    fun `a disconnected transfer gets one fresh session and ignores the old session callbacks`() {
        val feed = held()
        val photo = PackageName("app.alamos.photos")
        val transfer = Plan(3, listOf(
            Step.Open(settings),
            Step.ReadValue(At.Named(Label("Amount"))),
            Step.Open(photo),
            Step.TypeValue(At.Named(Label("Match amount"))),
        ))
        feed.start("Transfer", thread, transfer)
        val first = requireNotNull(opener.listener)
        first.onOpened(runner(Screen(settings, emptyList())))
        drain()

        first.onClosed()
        drain()

        assertEquals(listOf(transfer, transfer), opener.plans)
        assertEquals(1, opener.closed)
        first.onClosed()
        assertTrue(feed.running)
        val second = requireNotNull(opener.listener)
        second.onOpened(runner(Screen(settings, emptyList())))
        drain()
        second.onClosed()
        drain()

        assertEquals(2, opener.plans.size)
        assertEquals(2, opener.closed)
        assertFalse(feed.running)
    }

    private val states = mutableListOf<TaskState?>()

    private fun keep(state: TaskState?) {
        states += state?.let { shown -> shown.copy(thread = shown.thread.filter { it.work == null }.map { it.copy(key = "") }) }
        record(state)
    }

    private fun request(text: String) = UserRequest(RequestId(InputSource.VOICE, "turn-1"), text)

    private fun voice(id: String, text: String) = UserRequest(RequestId(InputSource.VOICE, id), text)

    private fun typed(id: String, text: String, taskId: String? = null) =
        UserRequest(RequestId(InputSource.CHAT, id), text, taskId = taskId)

    private val wifi = Screen(settings, listOf(Element(1, Role.ITEM, setOf(Flag.TAP), text = "Wi-Fi")))

    private fun text(request: UserRequest, delta: String) = turns.events(TurnEvent.Text(request.id.key, delta))

    private fun round(request: UserRequest) = turns.events(TurnEvent.Round(request.id.key, "claude-sonnet-5-5", null))

    private fun tools(request: UserRequest, vararg names: String) = turns.events(TurnEvent.Tools(request.id.key, names.mapIndexed { index, name -> ToolCall("call_$index", name, "{}") }))

    private fun ended(request: UserRequest, end: TurnEnd) = turns.events(TurnEvent.Ended(request.id.key, end))

    private fun reply(request: UserRequest, text: String) {
        text(request, text)
        round(request)
        ended(request, TurnEnd.Replied(text))
    }

    private val ends = mutableListOf<TaskEnd>()
    private var started = 0
    private val authored = TaskPresentation("Network settings", "I’ll open Settings to show Wi-Fi.")

    private fun startTask(plan: Plan, callId: String = "call_1", request: UserRequest = turns.sent.last()): Planning? {
        tools(request, ToolName.START_TASK)
        return turns.port.start(AgentTask(request, plan, authored, callId), { started++ }, { ends += it })
    }

    @Test
    fun `a typed message and a spoken follow up are published before dispatch even with an immediate reply`() {
        val feed = held()
        feed.observe(::keep)
        turns.onSend = { request ->
            val outgoing = feed.state?.thread?.lastOrNull { it.fromUser }
            assertEquals(request.text, outgoing?.text)
            reply(request, "Received")
        }
        assertTrue(feed.ask(typed("one", "First")))
        assertTrue(feed.ask(voice("two", "Next"), TaskIntent.WAKE))
        drain()
        assertEquals(listOf("First", "Received", "Next", "Received"),
            states.last()!!.thread.filter { it.work == null }.map { it.text })
    }

    @Test
    fun `a request stays in the chat while Alamos decides and when the turn fails`() {
        val feed = held()
        feed.observe(::keep)
        main.drain()

        assertTrue(feed.ask(request("Open Wi-Fi")))
        drain()

        assertEquals(listOf(request("Open Wi-Fi").id), turns.sent.map { it.id })
        assertEquals(1, turns.sessions)
        assertEquals(listOf("idle", "RUNNING 0/0 Deciding how to respond"), shown)
        assertEquals(TaskState("Open Wi-Fi", TaskStatus.RUNNING, thread, "Deciding how to respond", showTaskCard = false), states.last()?.copy(taskId = null))
        assertTrue(feed.running)

        ended(turns.sent.last(), TurnEnd.Failed("The planner is not connected."))
        drain()

        assertEquals(
            TaskState("Open Wi-Fi", TaskStatus.INCOMPLETE, thread, "The planner is not connected.", acceptsTextReply = true, showTaskCard = false),
            states.last()?.copy(taskId = null),
        )
        assertFalse(feed.running)
    }

    @Test
    fun `streamed text grows one message and the reply ends as a chat that accepts a reply`() {
        val ledger = MemoryTaskLedger("session-test")
        val feed = held(ledger)
        feed.observe(::keep)
        feed.ask(typed("hello", "Hello"))
        val sent = turns.sent.last()

        text(sent, "Hi")
        drain()
        assertEquals(listOf(Message(true, "Hello"), Message(false, "Hi")), states.last()?.thread)
        assertEquals("", states.last()?.step)
        assertEquals(TaskStatus.RUNNING, states.last()?.status)

        text(sent, "! How can I help?")
        round(sent)
        ended(sent, TurnEnd.Replied("Hi! How can I help?"))
        drain()

        val conversation = listOf(Message(true, "Hello"), Message(false, "Hi! How can I help?"))
        assertEquals(
            TaskState("", TaskStatus.DONE, conversation, "", acceptsTextReply = true, showTaskCard = false),
            states.last()?.copy(taskId = null),
        )
        assertEquals(ledger.selected()?.id, states.last()?.taskId)
        assertEquals("Hi! How can I help?", ledger.selected()?.turns?.single()?.reply)
        assertFalse(feed.running)
    }

    @Test
    fun `a read tool shows the device read until the text arrives`() {
        val feed = held()
        feed.observe(::keep)
        feed.ask(request("What did Peter send me?"))
        val sent = turns.sent.last()

        tools(sent, "read_notifications")
        drain()
        assertEquals("Checking device information", states.last()?.step)

        text(sent, "Peter sent")
        drain()
        assertEquals("", states.last()?.step)
    }

    @Test
    fun `start_task shows the task card, runs the plan and reports the run end one time`() {
        val ledger = MemoryTaskLedger("session-test")
        val feed = feed(wifi, ledger = ledger)
        feed.observe(::keep)
        feed.ask(request("Open Wi-Fi"))
        val sent = turns.sent.last()
        text(sent, "I will open Wi-Fi.")
        round(sent)

        assertTrue(startTask(plan("Wi-Fi")) != null)
        assertEquals(1, started)
        drain()

        assertEquals(
            listOf("RUNNING 0/2 Open Settings", "RUNNING 1/2 Select Wi-Fi", "RUNNING 2/2 ", "DONE 2/2 "),
            shown.distinct().takeLast(4),
        )
        assertEquals(listOf<TaskEnd>(TaskEnd.Ran(RunOutcome.Done, null)), ends)
        assertTrue(states.last()!!.showTaskCard)
        assertEquals(authored.title, states.last()!!.title)
        assertEquals(null, states.last()!!.result)
        assertFalse(states.last()!!.acceptsTextReply)
        assertTrue(feed.running)
        assertEquals("VOICE:turn-1/call_1", ledger.selected()?.turns?.single()?.runId)

        reply(sent, "Wi-Fi is open.")
        drain()

        assertEquals(
            listOf(Message(true, "Open Wi-Fi"), Message(false, "I will open Wi-Fi."), Message(false, "", listOf(app.alamos.task.ToolActivity("call_0", "start_task", kind = app.alamos.task.ActivityKind.TASK_START, state = app.alamos.task.ActivityState.DONE, detail = "start_task"))), Message(false, "Wi-Fi is open.")),
            states.last()!!.thread,
        )
        assertEquals(null, states.last()!!.result)
        assertTrue(states.last()!!.acceptsTextReply)
        assertEquals(TurnState.DONE, ledger.selected()?.turns?.single()?.state)
        assertEquals(null, ledger.selected()?.turns?.single()?.reply)
        assertFalse(feed.running)
    }

    @Test
    fun `a closing round that fails leaves the run summary on the card`() {
        val feed = feed(wifi)
        feed.observe(::keep)
        feed.ask(request("Open Wi-Fi"))
        startTask(plan("Wi-Fi"))
        drain()

        ended(turns.sent.last(), TurnEnd.Failed("Alamos cannot reach the service."))
        drain()

        assertEquals(TaskStatus.DONE, states.last()?.status)
        assertTrue(states.last()?.result is SummaryResult)
        assertTrue(states.last()!!.acceptsTextReply)
        assertFalse(feed.running)
    }

    @Test
    fun `the result check ends before the run end reaches the loop, with its verdict`() {
        val finalScreen = Screen(settings, emptyList())
        val request = request("Open Settings")
        lateinit var answer: (CheckResult) -> Unit
        val checker = ResultCheck { sent, checked, outcome, snapshot, done ->
            assertEquals(request.id, sent.id)
            assertEquals(request.text, sent.text)
            assertTrue(sent.taskId != null)
            assertEquals(plan(), checked)
            assertEquals(RunOutcome.Done, outcome)
            assertEquals(finalScreen, snapshot)
            assertEquals(2, screen.reads)
            assertEquals(1, openedClosed)
            answer = done
            Planning {}
        }
        val feed = feed(finalScreen, checker)
        feed.observe(::keep)
        feed.ask(request)
        startTask(plan())
        drain()

        assertTrue(feed.running)
        assertEquals("Check the result", states.last()?.step)
        assertEquals(emptyList(), ends)
        assertFalse(feed.ask(request))

        answer(CheckResult.Confirmed("Settings is open."))
        drain()

        assertEquals(listOf<TaskEnd>(TaskEnd.Ran(RunOutcome.Done, CheckResult.Confirmed("Settings is open."), finalScreen)), ends)
        assertEquals(TaskStatus.DONE, states.last()?.status)

        ended(turns.sent.last(), TurnEnd.Failed("Alamos cannot reach the service."))
        drain()
        assertEquals(SummaryResult("Settings is open."), states.last()?.result)
        assertFalse(feed.running)
    }

    @Test
    fun `a run of only call steps ends done with no final check`() {
        var checks = 0
        val checker = ResultCheck { _, _, _, _, _ ->
            checks++
            Planning {}
        }
        val calls = Plan(
            Language.CALL_VERSION,
            listOf(Step.Call(settings, "saveNote", mapOf("text" to "Buy milk"), StepClass.REVERSIBLE)),
            PlanGraph(listOf(StepNode("save", null, purpose = "Save the note"))),
            "Save a note",
        )
        val runner = PlanRunner(
            HiddenScreens { error("A call step has no screen.") }, NoTestTimers, {}, serial, MemoryPendingTransfers(),
            functions = { _, done ->
                done(FunctionOutcome.Returned("Buy milk"))
                AutoCloseable {}
            },
        )
        val open = PlanOpener { _, _, listener ->
            main.execute { listener.onOpened(runner) }
            AutoCloseable {}
        }
        val feed = build(open, checker)
        feed.observe(::keep)
        feed.ask(request("Save a note"))
        startTask(calls)
        drain()

        assertEquals(0, checks)
        assertEquals(listOf<TaskEnd>(TaskEnd.Ran(RunOutcome.Done, null, calls = mapOf(0 to FunctionOutcome.Returned("Buy milk")))), ends)
        assertEquals(TaskStatus.DONE, states.last()?.status)
    }

    @Test
    fun `a run that ends with peek gives the preview to the planner, with no final check`() {
        var checks = 0
        val checker = ResultCheck { _, _, _, _, _ ->
            checks++
            Planning {}
        }
        val peeks = Plan(
            Language.PEEK_VERSION,
            listOf(Step.Open(settings), Step.Match, Step.Peek),
            PlanGraph(
                listOf(
                    StepNode("launch", purpose = "Open Settings"),
                    StepNode("pairs", screen = null, purpose = "Pair the rows"),
                    StepNode("look", after = setOf(0), inputs = mapOf(ResultKind.PAIRS to 1), purpose = "Open the first item"),
                ),
            ),
            "Look at the first item",
        )
        val feed = feed(Screen(settings, emptyList()), checker)
        feed.observe(::keep)
        feed.ask(request("Look at the first item"))
        startTask(peeks)
        drain()

        assertEquals(0, checks)
        assertEquals(listOf<TaskEnd>(TaskEnd.Ran(RunOutcome.Done, null, preview = Preview(0, emptyList(), listShown = true))), ends)
        assertEquals(TaskStatus.DONE, states.last()?.status)
    }

    @Test
    fun `a run that only opens an app for the user has no final read and no final check`() {
        var checks = 0
        val checker = ResultCheck { _, _, _, _, _ ->
            checks++
            Planning {}
        }
        val shows = Plan(
            Language.SHOW_VERSION,
            listOf(Step.Open(settings), Step.Show),
            PlanGraph(listOf(StepNode("launch", purpose = "Open Settings"), StepNode("give", after = setOf(0), purpose = "Show Settings"))),
            "Show Settings",
        )
        val feed = feed(Screen(settings, emptyList()), checker)
        feed.observe(::keep)
        feed.ask(request("Show Settings"))
        startTask(shows)
        drain()

        assertEquals(listOf(SHOW_MARK), screen.actions)
        assertEquals(1, screen.reads)
        assertEquals(0, checks)
        assertEquals(listOf<TaskEnd>(TaskEnd.Ran(RunOutcome.Done, null)), ends)
        assertEquals(TaskStatus.DONE, states.last()?.status)
        assertEquals(true, states.last()?.onMainScreen)
    }

    @Test
    fun `stopping the final check cancels it, reports the result as not checked and ignores a late answer`() {
        var cancelled = false
        lateinit var answer: (CheckResult) -> Unit
        val checker = ResultCheck { _, _, _, _, done ->
            answer = done
            Planning { cancelled = true }
        }
        val feed = feed(Screen(settings, emptyList()), checker)
        feed.observe(::keep)
        feed.ask(request("Open Settings"))
        startTask(plan())
        drain()

        feed.stop()
        answer(CheckResult.Confirmed("Late answer"))
        ended(turns.sent.last(), TurnEnd.Stopped)
        drain()

        assertTrue(cancelled)
        assertEquals(1, turns.cancels)
        assertEquals(listOf<TaskEnd>(TaskEnd.Ran(RunOutcome.Done, CheckResult.Unchecked("Final check stopped."))), ends)
        assertFalse(feed.running)
        assertEquals(TaskStatus.STOPPED, states.last()?.status)
        assertEquals("Final check stopped.", states.last()?.step)
    }

    private fun irreversible(label: String, gone: String) = Plan(
        Language.FIRST_VERSION,
        listOf(Step.Open(settings), Step.Tap(At.Named(Label(label)), WrittenGoal.Gone(Label(gone)), StepClass.IRREVERSIBLE)),
    )

    private fun draft(control: String) = Screen(
        settings,
        listOf(Element(1, Role.TXT, emptySet(), text = "Draft"), Element(2, Role.BTN, setOf(Flag.TAP), text = control)),
    )

    @Test
    fun `with Allow All off, the card asks for Accept before the first step, and Accept runs each step with no second prompt`() {
        val ledger = MemoryTaskLedger("session-test")
        val feed = feed(draft("Send"), ledger = ledger)
        feed.observe(::keep)
        feed.ask(request("Send the draft"))

        assertTrue(startTask(irreversible("Send", "Draft")) != null)
        drain()

        val asked = states.last()!!
        assertEquals(TaskStatus.PROPOSED, asked.status)
        assertEquals(listOf(RunTaskState.ACCEPT, RunTaskState.DECLINE), asked.actions.map { it.id })
        assertTrue(asked.actions.first().primary)
        assertTrue("Send" in asked.step, asked.step)
        assertTrue(asked.showTaskCard)
        assertFalse(asked.acceptsTextReply)
        assertEquals(0, started)
        assertEquals(emptyList(), opener.plans)
        assertEquals(null, ledger.selected()?.turns?.single()?.runId)

        feed.action(RunTaskState.ACCEPT)
        drain()

        assertEquals(1, started)
        assertEquals(listOf("tap Send$ORDER_MARK"), screen.actions)
        assertEquals(1, states.count { it?.status == TaskStatus.PROPOSED })
        assertFalse(states.dropWhile { it?.status != TaskStatus.PROPOSED }.drop(1).any { it?.actions.orEmpty().isNotEmpty() })
        assertEquals("VOICE:turn-1/call_1", ledger.selected()?.turns?.single()?.runId)
    }

    @Test
    fun `Accept gives the task the rights of Allow All, so the requested order runs`() {
        val feed = feed(draft("Place order"))
        feed.ask(request("Order the cart"))
        startTask(irreversible("Place order", "Draft"))
        drain()

        feed.action(RunTaskState.ACCEPT)
        drain()

        assertEquals(listOf("tap Place order$ORDER_MARK"), screen.actions)
    }

    @Test
    fun `Decline, Stop and a closed Alamos screen end the proposed task as declined and no plan opens`() {
        val ledger = MemoryTaskLedger("session-test")
        val feed = held(ledger)
        feed.observe(::keep)
        feed.ask(request("Send the draft"))
        startTask(irreversible("Send", "Draft"))
        drain()

        feed.action(RunTaskState.DECLINE)
        feed.action(RunTaskState.ACCEPT)
        drain()

        assertEquals(listOf<TaskEnd>(TaskEnd.Declined), ends)
        assertEquals(0, started)
        assertEquals(emptyList(), opener.plans)
        assertEquals(TaskStatus.STOPPED, states.last()!!.status)
        assertEquals(emptyList(), states.last()!!.actions)
        assertEquals(TurnState.STOPPED, ledger.selected()?.turns?.single()?.state)

        ended(turns.sent.last(), TurnEnd.Replied("I did not send the draft."))
        drain()
        feed.ask(voice("turn-2", "Send the draft"))
        startTask(irreversible("Send", "Draft"), callId = "call_2")
        drain()
        feed.stop()
        ended(turns.sent.last(), TurnEnd.Stopped)
        drain()

        feed.ask(voice("turn-3", "Send the draft"))
        startTask(irreversible("Send", "Draft"), callId = "call_3")
        drain()
        feed.decline()
        ended(turns.sent.last(), TurnEnd.Stopped)
        drain()

        assertEquals(listOf<TaskEnd>(TaskEnd.Declined, TaskEnd.Declined, TaskEnd.Declined), ends)
        assertEquals(emptyList(), opener.plans)
        assertEquals(testRunStrings(RunText.CONSENT_DECLINED), states.last()!!.step)
    }

    @Test
    fun `with Allow All on, a task with a step that cannot be undone runs with no question`() {
        allowAll = true
        val feed = feed(draft("Place order"))
        feed.observe(::keep)
        feed.ask(request("Order the cart"))

        startTask(irreversible("Place order", "Draft"))
        drain()

        assertEquals(listOf("tap Place order$ORDER_MARK"), screen.actions)
        assertTrue(states.none { it?.status == TaskStatus.PROPOSED })
        assertTrue(states.all { it?.actions.orEmpty().isEmpty() })
    }

    @Test
    fun `stop_task stops the open run one time and the run end names the stop`() {
        val feed = held()
        feed.observe(::keep)
        feed.ask(request("Open Wi-Fi"))
        startTask(plan("Wi-Fi"))
        drain()

        assertTrue(turns.port.stop())
        drain()

        assertEquals(listOf<TaskEnd>(TaskEnd.Ran(RunOutcome.Stopped, null)), ends)
        assertFalse(turns.port.stop())
    }

    @Test
    fun `the handle of start_task stops its run and not a later run`() {
        val feed = held()
        feed.ask(request("Open Wi-Fi"))
        val first = checkNotNull(startTask(plan("Wi-Fi")))
        opener.listener!!.onFailed(FailureReason.NOT_ALLOWED)
        drain()
        checkNotNull(startTask(plan("Wi-Fi"), callId = "call_2"))
        drain()

        first.cancel()
        drain()

        assertTrue(feed.running)
        assertEquals(listOf("VOICE:turn-1/call_1", "VOICE:turn-1/call_2"), opener.runs)
        assertEquals(listOf<TaskEnd>(TaskEnd.Ran(RunOutcome.Failed(0, FailureReason.NOT_ALLOWED), null)), ends)
    }

    @Test
    fun `a second start_task during a run and a task of a closed turn do not start`() {
        val feed = held()
        feed.ask(request("Open Wi-Fi"))
        val sent = turns.sent.last()
        checkNotNull(startTask(plan("Wi-Fi")))

        assertEquals(null, startTask(plan("Wi-Fi"), callId = "call_2"))
        assertEquals(1, opener.plans.size)

        opener.listener!!.onFailed(FailureReason.NOT_ALLOWED)
        ended(sent, TurnEnd.Failed("Alamos cannot reach the service."))
        drain()
        feed.clear()
        drain()

        assertEquals(null, startTask(plan("Wi-Fi"), callId = "call_3", request = sent))
        assertEquals(1, opener.plans.size)
    }

    @Test
    fun `a message during a run goes to the loop, and the run end opens the closing turn`() {
        val feed = held()
        feed.observe(::keep)
        val first = voice("first", "Open Wi-Fi")
        feed.ask(first)
        startTask(plan("Wi-Fi"))
        drain()
        val running = checkNotNull(states.last())
        assertTrue(running.acceptsTextReply)

        assertTrue(feed.ask(typed("second", "Is it done?", running.taskId)))
        val second = turns.sent.last()
        assertEquals("CHAT:second", second.id.key)
        assertEquals(1, turns.sessions)
        assertFalse(feed.ask(typed("third", "And now?", running.taskId)))
        drain()
        assertFalse(states.last()!!.acceptsTextReply)

        ended(turns.sent.first(), TurnEnd.TaskRunning)
        reply(second, "Not yet.")
        drain()

        assertEquals(TaskStatus.RUNNING, states.last()?.status)
        assertTrue(states.last()!!.showTaskCard)
        assertTrue(states.last()!!.acceptsTextReply)
        assertEquals(listOf("Open Wi-Fi", "Is it done?", "Not yet."), states.last()!!.thread.filter { it.tools.isEmpty() }.map { it.text })
        assertTrue(feed.running)

        opener.listener!!.onFailed(FailureReason.NOT_ALLOWED)
        drain()
        assertEquals(listOf<TaskEnd>(TaskEnd.Ran(RunOutcome.Failed(0, FailureReason.NOT_ALLOWED), null)), ends)
        assertFalse(feed.running)

        text(second, "You did not allow the task.")
        drain()
        assertTrue(feed.running)
        round(second)
        ended(second, TurnEnd.Replied("You did not allow the task."))
        drain()

        assertEquals("You did not allow the task.", states.last()!!.thread.last().text)
        assertEquals(TaskStatus.INCOMPLETE, states.last()?.status)
        assertEquals("", states.last()?.step)
        assertFalse(feed.running)
    }

    @Test
    fun `a message that the loop refuses as busy is sent again when the open turn ends`() {
        val ledger = MemoryTaskLedger("session-test")
        val feed = held(ledger)
        feed.observe(::keep)
        val first = voice("first", "Open Wi-Fi")
        feed.ask(first)
        startTask(plan("Wi-Fi"))
        drain()

        assertTrue(feed.ask(typed("second", "Stop", states.last()?.taskId)))
        val second = turns.sent.last()
        ended(second, TurnEnd.Busy)
        drain()
        assertEquals(2, turns.sent.size)
        assertTrue(feed.running)
        assertFalse(feed.ask(typed("third", "Stop now", states.last()?.taskId)))

        opener.listener!!.onFailed(FailureReason.NOT_ALLOWED)
        reply(turns.sent.first(), "You did not allow the task.")
        drain()

        assertEquals(listOf("VOICE:first", "CHAT:second", "CHAT:second"), turns.sent.map { it.id.key })
        assertTrue(feed.running)
        assertEquals(TurnState.FAILED, ledger.selected()?.turn("VOICE:first")?.state)
    }

    @Test
    fun `stop while Alamos answers cancels the turn, and the stopped turn opens again as a chat`() {
        val ledger = MemoryTaskLedger("session-test")
        val feed = held(ledger)
        feed.observe(::keep)
        feed.ask(voice("planning", "Open Settings"))
        val task = checkNotNull(ledger.selected())
        drain()

        feed.stop()
        ended(turns.sent.last(), TurnEnd.Stopped)
        drain()

        assertEquals(1, turns.cancels)
        assertEquals("STOPPED 0/0 ", shown.last())
        assertEquals("Alamos stopped.", (states.last()?.result as SummaryResult).text)
        assertEquals(null, opener.listener)
        assertFalse(feed.running)

        val restarted = held(ledger)
        restarted.observe(::keep)
        main.drain()

        assertEquals(TaskStatus.DONE, states.last()?.status)
        assertEquals(listOf(Message(true, "Open Settings")), states.last()?.thread)
        assertNull(states.last()?.result)
        assertEquals(TurnState.STOPPED, ledger.find(task.id)?.turns?.single()?.state)
    }

    @Test
    fun `close while Alamos answers cancels the turn and clears it, and close during a run changes nothing`() {
        val feed = held()
        feed.observe(::record)
        feed.ask(request("Open Wi-Fi"))
        val sent = turns.sent.last()
        drain()

        feed.close()
        drain()
        text(sent, "Late text")
        ended(sent, TurnEnd.Stopped)
        drain()

        assertEquals(1, turns.cancels)
        assertEquals(listOf("idle", "RUNNING 0/0 Deciding how to respond", "idle"), shown)
        assertFalse(feed.running)

        feed.start("Saved", thread, plan("Saved networks"))
        drain()
        feed.close()
        drain()
        assertEquals("RUNNING 0/2 Open Settings", shown.last())
        assertTrue(feed.running)
    }

    @Test
    fun `one turn at a time, so a request or a run while a turn is open is refused`() {
        val feed = held()
        feed.observe(::record)
        assertTrue(feed.ask(request("Open Wi-Fi")))
        assertFalse(feed.ask(voice("other", "Call Peter")))
        assertFalse(feed.start("Saved", thread, plan("Saved networks")))
        feed.clear()
        drain()

        assertEquals(listOf(request("Open Wi-Fi").id), turns.sent.map { it.id })
        assertEquals("RUNNING 0/0 Deciding how to respond", shown.last())
    }

    @Test
    fun `a locked phone ends the request with the lock cause`() {
        val feed = held()
        feed.observe(::record)
        feed.ask(request("Open Wi-Fi"))

        ended(turns.sent.last(), TurnEnd.Locked)
        drain()

        assertEquals("INCOMPLETE 0/0 Unlock the phone to let Alamos plan the task.", shown.last())
        assertFalse(feed.running)
    }

    @Test
    fun `a reply and a wake continue the session on the screen, and a dismissed chat starts a new session`() {
        val feed = held()
        feed.observe(::keep)
        feed.ask(voice("first", "Hello"))
        reply(turns.sent.last(), "Hi!")
        drain()
        val taskId = checkNotNull(states.last()?.taskId)

        assertTrue(feed.ask(typed("second", "What can you do?", taskId)))
        reply(turns.sent.last(), "I can change settings.")
        assertTrue(feed.ask(voice("third", "And in Spanish?"), TaskIntent.WAKE))
        drain()

        assertEquals(1, turns.sessions)
        assertEquals(setOf(taskId), turns.sent.map { it.taskId }.toSet())
        assertEquals(
            listOf("Hello", "Hi!", "What can you do?", "I can change settings.", "And in Spanish?"),
            states.last()!!.thread.map { it.text },
        )
        assertEquals(listOf("Hello", "What can you do?"), turns.sent.last().earlier.map { it.request })

        reply(turns.sent.last(), "Puedo cambiar ajustes.")
        feed.clear()
        drain()
        assertEquals(null, states.last())

        assertTrue(feed.ask(voice("fourth", "Hello again"), TaskIntent.WAKE))
        drain()

        assertEquals(2, turns.sessions)
        assertTrue(turns.sent.last().taskId != taskId)
        assertEquals(emptyList(), turns.sent.last().earlier)
        assertEquals(listOf(Message(true, "Hello again")), states.last()!!.thread)
    }

    @Test
    fun `an external request and a saved plan each start a new session`() {
        val feed = feed(wifi)
        feed.ask(voice("first", "Open Settings"))
        ended(turns.sent.last(), TurnEnd.Locked)
        drain()

        assertTrue(feed.ask(typed("external", "Open Camera").copy(intent = TaskIntent.NEW), TaskIntent.NEW))
        ended(turns.sent.last(), TurnEnd.Locked)
        drain()
        assertTrue(feed.ask(typed("after-external", "Open Clock")))
        ended(turns.sent.last(), TurnEnd.Locked)
        drain()
        assertEquals(2, turns.sessions)
        assertEquals(listOf(emptyList(), emptyList(), listOf(TaskTurn("Open Camera"))), turns.sent.map { it.earlier })

        assertTrue(feed.start("Saved", thread, plan()))
        drain()
        assertEquals(3, turns.sessions)
    }

    @Test
    fun `a task that a previous process left is restored with its thread and the next request continues it`() {
        val ledger = MemoryTaskLedger("session-test")
        val first = feed(wifi, ledger = ledger)
        val asked = voice("first", "Open Settings")
        first.ask(asked)
        startTask(plan())
        drain()
        reply(turns.sent.last(), "Settings is open.")
        drain()

        val session = listOf(
            AgentMessage.User("Open Settings"),
            AgentMessage.Assistant(null, emptyList(), "a1.state"),
            AgentMessage.Tool("call_1", "{\"status\":\"confirmed\"}"),
            AgentMessage.Assistant("Settings is open.", emptyList(), null),
        )
        val restarted = build(opener, ledger = ledger, session = session)
        restarted.observe(::keep)
        main.drain()

        assertEquals(TaskStatus.DONE, states.last()?.status)
        assertTrue(states.last()!!.showTaskCard)
        assertEquals(listOf(Message(true, "Open Settings"), Message(false, "Settings is open.")), states.last()!!.thread)
        assertEquals(asked.id.key, ledger.selected()?.turns?.single()?.requestId)

        assertTrue(restarted.ask(voice("second", "Open Bluetooth too")))
        drain()
        assertEquals("Open Settings", turns.sent.last().earlier.single().request)
        assertEquals(ledger.selected()?.id, turns.sent.last().taskId)
        assertEquals(1, turns.sessions)
        assertFalse(states.last()!!.showTaskCard)
        assertEquals("Open Bluetooth too", states.last()!!.thread.last().text)
    }

    @Test
    fun `a previously selected stopped task opens again as a chat and the next request continues it`() {
        val ledger = MemoryTaskLedger("session-test")
        val stopped = TaskRecord(
            "task-stopped", InputSource.VOICE, 1L,
            listOf(
                TurnRecord(
                    "VOICE:stopped", "Open Settings", InputSource.VOICE, 1L,
                    TurnState.STOPPED, plan = plan(), reached = 1,
                ),
            ),
        )
        ledger.save(stopped)

        val restarted = held(ledger)
        restarted.observe(::keep)
        main.drain()

        assertEquals(listOf(Message(true, "Open Settings")), states.last()?.thread)
        assertTrue(states.last()!!.showTaskCard.not())
        assertEquals(stopped, ledger.selected())
        assertTrue(restarted.ask(voice("next", "Open Bluetooth")))
        assertEquals("task-stopped", turns.sent.single().taskId)
        assertEquals(0, turns.sessions)
    }

    @Test
    fun `chat survives a restart from the task record when the session did not read`() {
        val ledger = MemoryTaskLedger("session-test")
        val feed = held(ledger)
        feed.observe(::keep)
        feed.ask(voice("greeting", "Hello"))
        reply(turns.sent.last(), "Hi! How can I help?")
        drain()
        val conversation = states.last()!!

        val saved = checkNotNull(ledger.selected())
        val decoded = checkNotNull(TaskFacts.read(saved.source, saved.createdAt, TaskFacts.write(saved.turns)))
        assertEquals(saved.turns, decoded)
        ledger.save(saved.copy(turns = decoded))
        val restarted = held(ledger)
        restarted.observe(::keep)
        main.drain()
        assertEquals(conversation, states.last())

        assertTrue(restarted.ask(voice("follow-up", "What can you do?"), TaskIntent.WAKE))
        val context = turns.sent.last().earlier.single()
        assertEquals("Hello", context.request)
        assertEquals("Hi! How can I help?", context.reply)
        drain()
        assertEquals(conversation.thread + Message(true, "What can you do?"), states.last()?.thread)
    }

    @Test
    fun `a task card takes its presentation from start_task and keeps it after a restart`() {
        val ledger = MemoryTaskLedger("session-test")
        val feed = feed(wifi, ledger = ledger)
        feed.observe(::keep)
        feed.ask(voice("settings", "Show me how the network is set up"))
        drain()
        assertFalse(states.last()!!.showTaskCard)

        startTask(plan())
        drain()
        assertTrue(states.last()!!.showTaskCard)
        assertEquals(authored.title, states.last()!!.title)

        val saved = checkNotNull(ledger.selected())
        val decoded = checkNotNull(TaskFacts.read(saved.source, saved.createdAt, TaskFacts.write(saved.turns)))
        assertEquals(authored, decoded.single().presentation)
        ledger.save(saved.copy(turns = decoded))
        held(ledger).observe(::keep)
        main.drain()
        assertEquals(authored.title, states.last()!!.title)
    }

    @Test
    fun `an interrupted task shows as interrupted and is not run again`() {
        val ledger = MemoryTaskLedger("session-test")
        val feed = held(ledger)
        val asked = voice("unfinished", "Open Settings")
        feed.ask(asked)
        startTask(plan())
        drain()
        val sent = turns.sent.size

        val restarted = held(ledger)
        restarted.observe(::keep)
        main.drain()

        assertEquals(TaskStatus.INTERRUPTED, states.last()?.status)
        assertFalse(restarted.ask(asked))
        assertEquals(sent, turns.sent.size)
    }

    @Test
    fun `a restored message without a reply asks for a new message instead of resuming a task`() {
        val ledger = MemoryTaskLedger("session-test")
        val request = voice("old-hello", "Hello")
        val first = held(ledger)
        first.ask(request)
        drain()

        val restarted = held(ledger)
        restarted.observe(::keep)
        main.drain()

        val state = checkNotNull(states.last())
        assertFalse(state.showTaskCard)
        assertTrue(state.actions.isEmpty())
        assertEquals("No reply was received. You can send your message again.", state.step)
        assertEquals(listOf(Message(true, "Hello")), state.thread)
        assertEquals(listOf(request.id), turns.sent.map { it.id })
    }

    @Test
    fun `a request that was dispatched before the restart is sent again`() {
        val ledger = MemoryTaskLedger("session-test")
        ledger.save(
            TaskRecord(
                "task-boot", InputSource.VOICE, 1L,
                listOf(TurnRecord("VOICE:boot", "Open Settings", InputSource.VOICE, 1L, TurnState.DISPATCHED)),
            ),
        )
        val restarted = held(ledger)
        restarted.ask(voice("boot", "Open Settings"))
        drain()

        assertEquals(listOf("VOICE:boot"), turns.sent.map { it.id.key })
        assertEquals("task-boot", turns.sent.single().taskId)
        assertEquals(0, turns.sessions)
    }

    @Test
    fun `a restored transfer runs again on its task with no action of the user and ends that turn`() {
        val ledger = MemoryTaskLedger("session-test")
        ledger.save(
            TaskRecord(
                "task-1", InputSource.VOICE, 1L,
                listOf(
                    TurnRecord("VOICE:run-1", "Open Settings", InputSource.VOICE, 1L, TurnState.PLANNED, "VOICE:run-1", plan()),
                ),
            ),
        )
        val feed = feed(wifi, ledger = ledger)
        feed.observe(::keep)
        feed.restore("VOICE:run-1", plan())
        drain()

        assertEquals(TurnState.DONE, ledger.selected()?.turns?.single()?.state)
        assertEquals(TaskStatus.DONE, states.last()?.status)
    }

    @Test
    fun `a repeated completed request is not sent and not run again`() {
        val feed = feed(wifi)
        val asked = voice("once", "Open Wi-Fi")
        feed.ask(asked)
        startTask(plan("Wi-Fi"))
        drain()
        reply(turns.sent.last(), "Wi-Fi is open.")
        drain()
        val actions = screen.actions.size
        val states = shown.size

        assertFalse(feed.ask(asked))
        drain()

        assertEquals(1, turns.sent.size)
        assertEquals(actions, screen.actions.size)
        assertEquals(states, shown.size)
    }

    @Test
    fun `two tasks of one session reach the screen executor with the goal and the latest correction`() {
        val detail = Screen(settings, listOf(Element(1, Role.BTN, setOf(Flag.TAP), text = "Back")))
        val tasks = mutableListOf<String>()
        val feed = feed(detail, decision = ScreenDecision { request, done ->
            tasks += request.task
            done(null)
            DecisionCall {}
        })
        val goal = "Find each receipt. " + "g".repeat(3_981)
        val correction = "Do not submit. " + "c".repeat(3_985)
        feed.ask(voice("first", goal))
        startTask(plan())
        drain()
        reply(turns.sent.last(), "Done.")
        drain()
        assertTrue(feed.ask(voice("third", correction)))
        startTask(readRows(), callId = "call_2")
        drain()

        assertEquals(listOf(4_000, 4_000), listOf(goal.length, correction.length))
        assertEquals(listOf("$goal\n$correction"), tasks)
    }

    private fun readRows(): Plan = (PlanCheck({ setOf(settings.name) }).check(JsonText.read(
        "{\"v\":5,\"task\":\"Read rows\",\"steps\":[" +
            "{\"do\":\"open\",\"id\":\"open\",\"app\":\"${settings.name}\",\"screen\":\"settings\",\"after\":[],\"purpose\":\"Open\"}," +
            "{\"do\":\"read_rows\",\"id\":\"rows\",\"screen\":\"settings\",\"after\":[],\"purpose\":\"Read the rows\"}]}",
    )) as PlanCheckResult.Valid).plan

    @Test
    fun `a reply that names another task is refused and no task changes`() {
        val feed = held()
        feed.observe(::keep)
        feed.ask(typed("first", "Get me a ride with Uber"))
        reply(turns.sent.last(), "Uber is not installed.")
        drain()
        val staleId = checkNotNull(states.last()?.taskId)

        feed.ask(typed("other", "Open Camera").copy(intent = TaskIntent.NEW), TaskIntent.NEW)
        ended(turns.sent.last(), TurnEnd.Locked)
        drain()
        val sent = turns.sent.size

        assertFalse(feed.ask(typed("late", "Use DiDi instead", staleId)))
        drain()

        assertEquals(sent, turns.sent.size)
        assertEquals(testRunStrings(RunText.STALE_REPLY), states.last()?.step)
        assertTrue(states.last()?.taskId == null)
        assertTrue(states.last()?.acceptsTextReply == false)
    }

    @Test
    fun `a request is not sent when the ledger cannot save it`() {
        val ledger = object : TaskLedger {
            override fun sessionId(): String = "session-test"
            override fun selected(): TaskRecord? = null
            override fun find(taskId: String): TaskRecord? = null
            override fun list(): List<TaskRecord> = emptyList()
            override fun save(task: TaskRecord) = error("The journal is closed.")
            override fun select(taskId: String?) = Unit
            override fun remove(taskId: String) = Unit
        }
        val feed = build(opener, ledger = ledger)
        feed.observe(::keep)

        assertFalse(feed.ask(voice("first", "Open Settings")))
        drain()

        assertEquals(0, turns.sent.size)
        assertEquals(testRunStrings(RunText.HISTORY_UNSAVED), states.last()?.step)
        assertTrue(states.last()?.taskId == null)
    }

    @Test
    fun `a session that the loop cannot save shows the history cause`() {
        val feed = held()
        feed.observe(::keep)
        feed.ask(voice("first", "Hello"))

        ended(turns.sent.last(), TurnEnd.Unsaved)
        drain()

        assertEquals(testRunStrings(RunText.HISTORY_UNSAVED), states.last()?.step)
        assertFalse(feed.running)
    }

    @Test
    fun `the read receipt carries the time that the agent received the message and a later state keeps it`() {
        val feed = held()
        feed.observe(::keep)
        feed.ask(typed("hello", "Hello"))
        val sent = turns.sent.last()
        drain()
        assertNull(states.last()?.read)

        now = 42_000
        turns.events(TurnEvent.Received(sent.id.key))
        now = 99_000
        reply(sent, "Hi")
        drain()

        assertEquals(ReadReceipt(0, 42_000), states.last()?.read)

        feed.ask(typed("more", "What can you do?"))
        drain()

        assertEquals(ReadReceipt(0, 42_000), states.last()?.read)
        assertEquals(3, states.last()?.thread?.size)
    }

    @Test
    fun `a restored thread shows the stored read time of its last request`() {
        val ledger = MemoryTaskLedger("session-test")
        val first = held(ledger)
        val request = typed("hello", "Hello")
        first.ask(request)
        now = 42_000
        turns.events(TurnEvent.Received(request.id.key))
        reply(request, "Hi")
        drain()

        now = 99_000
        val session = listOf(AgentMessage.User("Hello"), AgentMessage.Assistant("Hi", emptyList(), null))
        val restarted = build(opener, ledger = ledger, session = session)
        restarted.observe(::keep)
        main.drain()

        assertEquals(ReadReceipt(0, 42_000), states.last()?.read)
    }

    @Test
    fun `a restored request that the agent did not receive has no read receipt`() {
        val ledger = MemoryTaskLedger("session-test")
        held(ledger).ask(voice("old-hello", "Hello"))
        drain()

        val restarted = held(ledger)
        restarted.observe(::keep)
        main.drain()

        assertEquals(listOf(Message(true, "Hello")), states.last()?.thread)
        assertNull(states.last()?.read)
    }

    private companion object {
        const val ORDER_MARK = " may order or pay"
        const val SHOW_MARK = "show"
    }
}
