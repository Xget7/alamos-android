package app.alamos.agent.ui.task

import app.alamos.agent.domain.agent.AgentSession
import app.alamos.agent.domain.agent.AgentMessage
import app.alamos.agent.domain.agent.AgentTask
import app.alamos.agent.domain.agent.AgentTools
import app.alamos.agent.domain.agent.AgentTurnLoop
import app.alamos.agent.domain.agent.AgentWire
import app.alamos.agent.domain.agent.ChatLinks
import app.alamos.agent.domain.agent.FinishReason
import app.alamos.agent.domain.agent.MemoryAgentSessions
import app.alamos.agent.domain.agent.StreamSignal
import app.alamos.agent.domain.agent.ToolCall
import app.alamos.agent.domain.agent.ToolName
import app.alamos.agent.domain.agent.ToolProgress
import app.alamos.agent.domain.agent.ToolResults
import app.alamos.agent.domain.agent.ToolTurn
import app.alamos.agent.domain.agent.TurnContext
import app.alamos.agent.domain.agent.TurnStreamPost
import app.alamos.agent.domain.agent.ended
import app.alamos.agent.domain.command.Element
import app.alamos.agent.domain.command.PackageName
import app.alamos.agent.domain.command.Plan
import app.alamos.agent.domain.command.Screen
import app.alamos.agent.domain.command.ScrollDirection
import app.alamos.agent.domain.executor.ActionResult
import app.alamos.agent.domain.executor.FailureReason
import app.alamos.agent.domain.executor.HiddenScreen
import app.alamos.agent.domain.executor.HiddenScreens
import app.alamos.agent.domain.executor.MemoryPendingTransfers
import app.alamos.agent.domain.executor.NoTestTimers
import app.alamos.agent.domain.executor.OpenListener
import app.alamos.agent.domain.executor.PlanOpener
import app.alamos.agent.domain.executor.PlanRunner
import app.alamos.agent.domain.executor.ScreenEvent
import app.alamos.agent.domain.executor.Watch
import app.alamos.agent.domain.json.JsonText
import app.alamos.agent.domain.orchestrator.InputSource
import app.alamos.agent.domain.orchestrator.MemoryTaskLedger
import app.alamos.agent.domain.orchestrator.RequestId
import app.alamos.agent.domain.orchestrator.ResultCheck
import app.alamos.agent.domain.orchestrator.ServiceMessages
import app.alamos.agent.domain.orchestrator.TaskIntent
import app.alamos.agent.domain.orchestrator.TaskPresentation
import app.alamos.agent.domain.orchestrator.UserRequest
import app.alamos.agent.domain.planner.read.Planning
import app.alamos.task.ToolActivity
import app.alamos.task.TaskState
import java.util.concurrent.Executor

/** The real feed, turn loop and plan runner. Only the model link, the hidden screen and the timers are fakes. */
internal class ChatRig(
    private val plan: Plan,
    private val phone: Phone = Phone(Screen(PackageName("com.android.settings"), emptyList())),
    checker: ResultCheck? = null,
    /** The hidden screen opens only when the test says it. */
    private val holdsOpening: Boolean = false,
) {
    class Queue : Executor {
        private val held = ArrayDeque<Runnable>()

        override fun execute(command: Runnable) {
            held.addLast(command)
        }

        fun drain() {
            while (true) (held.removeFirstOrNull() ?: return).run()
        }
    }

    class Phone(var screen: Screen) : HiddenScreen {
        val actions = mutableListOf<String>()
        var gives = true
        var gaveScreens = 0
            private set
        /** A read that a test holds open, such as the final read. */
        var holdsReads: () -> Boolean = { false }
        var afterRead: () -> Unit = {}

        override fun watch(changed: (ScreenEvent) -> Unit) = Watch {}

        override fun read(app: PackageName?, done: (Screen?) -> Unit) {
            if (holdsReads()) return
            done(screen)
            afterRead()
        }

        override fun open(app: PackageName, done: (ActionResult) -> Unit) = done(ActionResult.DONE)

        override fun tap(element: Element, mayOrderOrPay: Boolean, done: (ActionResult) -> Unit) {
            actions += "tap ${element.label}"
            done(ActionResult.DONE)
        }

        override fun scroll(app: PackageName, direction: ScrollDirection, done: (ActionResult) -> Unit) = done(ActionResult.FAILED)

        override fun type(element: Element, text: String, done: (ActionResult) -> Unit) = done(ActionResult.DONE)

        override fun show(done: (ActionResult) -> Unit) {
            if (gives) gaveScreens++
            done(if (gives) ActionResult.DONE else ActionResult.FAILED)
        }
    }

    private class Link : TurnStreamPost {
        val bodies = mutableListOf<Map<String, Any?>>()
        val signals = mutableListOf<(StreamSignal) -> Unit>()
        val cancelled = mutableSetOf<Int>()

        override fun stream(body: Map<String, Any?>, signal: (StreamSignal) -> Unit): Planning {
            val index = bodies.size
            bodies += body
            signals += signal
            return Planning { cancelled += index }
        }
    }

    private val main = Queue()
    private val owner = Queue()
    private val serial = Queue()
    private val archive = Queue()
    private val link = Link()
    private var ids = 0
    val sessions = MemoryAgentSessions()
    val ledger = MemoryTaskLedger(SESSION)
    val states = mutableListOf<TaskState?>()
    var opening: OpenListener? = null
        private set
    var closedScreens = 0
        private set

    private val context = TurnContext(InputSource.CHAT, "en-US", "UTC", "2026-12-01T13:42:00Z", null, "state", "index", "")

    private val opener = PlanOpener { _, _, listener ->
        opening = listener
        if (!holdsOpening) main.execute { open() }
        var closed = false
        AutoCloseable {
            if (!closed) closedScreens++
            closed = true
        }
    }

    val feed: RunFeed = RunFeed(
        opener, RunTaskState(testRunStrings) { "Settings" }, main, checker = checker, ledger = ledger,
        archive = StoredChats(sessions, ledger, archive, main),
        agent = { port, listener ->
            val tools = object : AgentTools {
                override fun call(call: ToolCall, turn: ToolTurn, progress: (ToolProgress) -> Unit): Planning {
                    var run: Planning? = null
                    main.execute {
                        run = port.start(
                            AgentTask(turn.request, plan, TaskPresentation("Task", "Do the task."), call.id),
                            { progress(ToolProgress.Started) },
                            { progress(ToolProgress.Done(ToolResults.ended(it))) },
                        )
                    }
                    return Planning { main.execute { run?.cancel() } }
                }

                override fun release() = Unit
            }
            AgentTurnLoop(
                sessions, link, tools, { context }, { false }, ServiceMessages { it.name }, owner, main, listener, { (++ids).toString() },
            )
        },
    ).also {
        it.load(SESSION, null)
        it.observe { state -> states += state }
    }

    /** The number of model rounds that the loop posted. */
    val rounds: Int get() = link.bodies.size

    val state: TaskState get() = checkNotNull(states.last())

    fun settle() = repeat(8) {
        owner.drain()
        main.drain()
        serial.drain()
    }

    /** The archive answers the reads that wait. */
    fun loadChats() {
        archive.drain()
        settle()
    }

    /** The hidden screen is ready, and the runner starts on it. */
    fun open() {
        checkNotNull(opening).onOpened(PlanRunner(HiddenScreens { phone }, NoTestTimers, {}, serial, MemoryPendingTransfers()))
    }

    fun failOpening(reason: FailureReason) = failOpeningWhile(reason) {}

    /** The task fails and [act] runs before the feed hears of the report that the loop posts. */
    fun failOpeningWhile(reason: FailureReason, act: () -> Unit) {
        checkNotNull(opening).onFailed(reason)
        owner.drain()
        act()
        settle()
    }

    fun ask(id: String, text: String, intent: TaskIntent = TaskIntent.CONTINUE): Boolean =
        feed.ask(UserRequest(RequestId(InputSource.CHAT, id), text, taskId = null), intent).also { settle() }

    fun words(round: Int, text: String) {
        chunk(round, JsonText.write(mapOf("content" to text)))
        settle()
    }

    fun reply(round: Int, text: String) {
        chunk(round, JsonText.write(mapOf("content" to text)))
        finish(round, FinishReason.STOP)
    }

    fun startTask(round: Int) {
        val call = AgentWire.toolCall(ToolCall(CALL, ToolName.START_TASK, "{}")) + ("index" to 0)
        chunk(round, JsonText.write(mapOf("tool_calls" to listOf(call))))
        finish(round, FinishReason.TOOL_CALLS)
    }

    fun cut(round: Int) {
        link.signals[round](StreamSignal.Closed)
        settle()
    }

    fun cancelled(round: Int) = round in link.cancelled

    fun sessionOf(round: Int) = link.bodies[round]["sessionId"]

    /** The last tool result or run report that the model gets in this round. */
    fun resultIn(round: Int): Map<*, *> {
        val message = (link.bodies[round]["messages"] as List<*>).map { it as Map<*, *> }
            .last { it["role"] == "tool" || it["role"] == "system" }
        return JsonText.read(message["content"] as String) as Map<*, *>
    }

    fun bubbles(): List<String> = state.thread.filter { it.text.isNotEmpty() }.map { (if (it.fromUser) "user: " else "alamos: ") + it.text }

    fun taskRow(): ToolActivity = state.thread.flatMap { it.tools }.single { it.id == CALL }

    /** A chat that the archive has and that is not on the screen. */
    fun savedChat(id: String, words: String): String {
        val chat = ChatLinks.sessionOf(id)
        sessions.save(AgentSession(chat, listOf(AgentMessage.User(words), AgentMessage.Assistant("Sure.", emptyList(), null))))
        sessions.clear()
        return chat
    }

    private fun chunk(round: Int, delta: String, tail: String = "") = link.signals[round](
        StreamSignal.Data(
            """{"id":"${link.bodies[round]["requestId"]}","object":"chat.completion.chunk","choices":[{"index":0,"delta":$delta$tail}]}""",
        ),
    )

    private fun finish(round: Int, reason: FinishReason) {
        chunk(round, "{}", ""","finish_reason":"${reason.wire}"""")
        link.signals[round](StreamSignal.Data("[DONE]"))
        settle()
    }

    companion object {
        const val CALL = "call_task"
        private const val SESSION = "session-test"
    }
}
