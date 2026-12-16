package app.alamos.agent.ui.task

import app.alamos.agent.domain.agent.AgentTask
import app.alamos.agent.domain.agent.AgentTurns
import app.alamos.agent.domain.agent.TaskEnd
import app.alamos.agent.domain.agent.TaskPort
import app.alamos.agent.domain.agent.TurnEnd
import app.alamos.agent.domain.agent.TurnEvent
import app.alamos.agent.domain.command.At
import app.alamos.agent.domain.command.Element
import app.alamos.agent.domain.command.Flag
import app.alamos.agent.domain.command.Label
import app.alamos.agent.domain.command.Language
import app.alamos.agent.domain.command.PackageName
import app.alamos.agent.domain.command.Plan
import app.alamos.agent.domain.command.PlanGraph
import app.alamos.agent.domain.command.Role
import app.alamos.agent.domain.command.Screen
import app.alamos.agent.domain.command.ScrollDirection
import app.alamos.agent.domain.command.Step
import app.alamos.agent.domain.command.StepClass
import app.alamos.agent.domain.command.StepNode
import app.alamos.agent.domain.command.WrittenGoal
import app.alamos.agent.domain.executor.ActionResult
import app.alamos.agent.domain.executor.NoTestTimers
import app.alamos.agent.domain.executor.HiddenScreen
import app.alamos.agent.domain.executor.HiddenScreens
import app.alamos.agent.domain.executor.ScreenEvent
import app.alamos.agent.domain.executor.PlanOpener
import app.alamos.agent.domain.executor.MemoryPendingTransfers
import app.alamos.agent.domain.executor.PlanRunner
import app.alamos.agent.domain.executor.Watch
import app.alamos.agent.domain.function.FunctionOutcome
import app.alamos.agent.domain.orchestrator.InputSource
import app.alamos.agent.domain.orchestrator.RequestId
import app.alamos.agent.domain.orchestrator.TaskPresentation
import app.alamos.agent.domain.orchestrator.UserRequest
import app.alamos.agent.domain.turn.TurnDisplay
import app.alamos.agent.ui.session.SessionScene
import app.alamos.agent.ui.session.sessionSceneOf
import app.alamos.task.Message
import app.alamos.task.TaskState
import app.alamos.task.TaskStatus
import java.util.concurrent.Executor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AlamosWindowTest {
    private val settings = PackageName("com.android.settings")
    private val wifi = Screen(settings, listOf(Element(1, Role.ITEM, setOf(Flag.TAP), text = "Wi-Fi")))
    private val thread = listOf(Message(fromUser = true, text = "Open Wi-Fi"))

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
        override fun watch(changed: (ScreenEvent) -> Unit) = Watch {}
        override fun read(app: PackageName?, done: (Screen?) -> Unit) = done(screen)
        override fun open(app: PackageName, done: (ActionResult) -> Unit) = done(ActionResult.DONE)
        override fun tap(element: Element, mayOrderOrPay: Boolean, done: (ActionResult) -> Unit) = done(ActionResult.DONE)
        override fun scroll(app: PackageName, direction: ScrollDirection, done: (ActionResult) -> Unit) = done(ActionResult.FAILED)

        override fun type(element: Element, text: String, done: (ActionResult) -> Unit) = done(ActionResult.DONE)
    }

    private class Surface : TaskSurface {
        val shown = mutableListOf<String>()
        var hides = 0

        override fun show(state: TaskState?) {
            val line = state?.let { "${it.status} ${it.reached}/${it.steps.size}" } ?: "none"
            if (line != shown.lastOrNull()) shown += line
        }

        override fun hide() {
            hides++
        }
    }

    private val serial = QueueExecutor()
    private val main = QueueExecutor()
    private val surface = Surface()
    private val runner = PlanRunner(StillScreen(wifi), NoTestTimers, {}, serial, MemoryPendingTransfers())
    private val opener = PlanOpener { _, _, listener ->
        main.execute { listener.onOpened(runner) }
        AutoCloseable {}
    }
    private var cancelled = 0
    private var events: ((TurnEvent) -> Unit)? = null
    private var tasks: TaskPort? = null
    private val feed = feedOf(opener)

    private fun feedOf(opener: PlanOpener) = RunFeed(
        opener, RunTaskState(testRunStrings) { "Settings" }, main,
        agent = { port, listener ->
            tasks = port
            events = listener
            object : AgentTurns {
                override fun send(request: UserRequest) = Unit

                override fun cancel() {
                    cancelled++
                }

                override fun newSession(id: String) = Unit

                override fun openSession(id: String) = Unit
            }
        },
    ).also { it.load("session-test", null) }
    private val window = AlamosWindow(surface)
    private val holds: Boolean
        get() = sessionSceneOf(TurnDisplay.State(1, TurnDisplay.Phase.IDLE, ""), window.state, window.known, asking = false) != SessionScene.Closed

    private fun drain() {
        repeat(3) {
            serial.drain()
            main.drain()
        }
    }

    private fun plan(goal: String) = Plan(
        Language.FIRST_VERSION,
        listOf(Step.Open(settings), Step.Tap(At.Named(Label(goal)), WrittenGoal.Shown(Label(goal)), StepClass.REVERSIBLE)),
    )

    @Test
    fun `the window holds the session until it knows the feed, then only while a run has a state`() {
        assertTrue(holds)

        window.link(feed)
        drain()
        assertFalse(holds)

        feed.start("Wi-Fi", thread, plan("Wi-Fi"))
        drain()
        assertTrue(holds)
        assertEquals(listOf("none", "RUNNING 0/2", "RUNNING 1/2", "RUNNING 2/2", "DONE 2/2"), surface.shown)
    }

    @Test
    fun `stop on the window stops the run, and the window shows the stopped task`() {
        window.link(feed)
        feed.start("Saved", thread, plan("Saved networks"))
        drain()

        window.stop()
        drain()

        assertEquals("STOPPED 1/2", surface.shown.last())
        assertTrue(holds)
    }

    @Test
    fun `reopening shows the chat without the stopped task if it stopped after the window hid`() {
        window.link(feed)
        feed.start("Saved", thread, plan("Saved networks"))
        drain()

        window.dismiss()
        feed.stop()
        drain()
        assertEquals("STOPPED 1/2", surface.shown.last())

        window.reopen()
        drain()
        assertEquals("DONE 0/0", surface.shown.last())
        assertEquals(TaskStatus.DONE, window.state?.status)
    }

    @Test
    fun `a window that links after a task stopped shows the chat and not the stopped task`() {
        feed.start("Saved", thread, plan("Saved networks"))
        drain()
        feed.stop()
        drain()

        window.link(feed)
        drain()
        assertEquals(listOf("DONE 0/0"), surface.shown)
    }

    @Test
    fun `close after the end clears the task and hides the window`() {
        window.link(feed)
        feed.start("Wi-Fi", thread, plan("Wi-Fi"))
        drain()

        window.close()
        drain()

        assertEquals(1, surface.hides)
        assertEquals("none", surface.shown.last())
        assertFalse(holds)
        assertTrue(feed.start("Again", thread, plan("Wi-Fi")))
    }

    @Test
    fun `close while the run works hides the window and the run goes on`() {
        window.link(feed)
        feed.start("Saved", thread, plan("Saved networks"))
        drain()

        window.close()
        drain()

        assertEquals(1, surface.hides)
        assertEquals("RUNNING 1/2", surface.shown.last())
        assertTrue(holds)
        assertFalse(feed.start("Again", thread, plan("Wi-Fi")))
    }

    @Test
    fun `leaving the window after the end clears the task, and leaving while the run works keeps it`() {
        window.link(feed)
        feed.start("Saved", thread, plan("Saved networks"))
        drain()
        window.dismiss()
        drain()
        assertEquals("RUNNING 1/2", surface.shown.last())

        window.stop()
        drain()
        window.dismiss()
        drain()

        assertEquals("none", surface.shown.last())
        assertEquals(0, surface.hides)
        assertTrue(window.known)
    }

    @Test
    fun `the window hides one time when a function gives its app the main screen, and a later window shows the task`() {
        val runner = PlanRunner(
            HiddenScreens { error("A call step has no screen.") }, NoTestTimers, {}, serial, MemoryPendingTransfers(),
            functions = { _, done ->
                done(FunctionOutcome.Returned("{}"))
                AutoCloseable {}
            },
        )
        val calls = feedOf { _, _, listener ->
            main.execute { listener.onOpened(runner) }
            AutoCloseable {}
        }
        fun call(shows: Boolean) = Plan(
            Language.CALL_VERSION,
            listOf(Step.Call(settings, "showPanel", emptyMap(), StepClass.REVERSIBLE, shows)),
            PlanGraph(listOf(StepNode("show", null, purpose = "Show the panel"))),
            "Show the panel",
        )
        window.link(calls)
        drain()

        assertTrue(calls.start("Panel", thread, call(shows = false)))
        drain()
        assertEquals(0, surface.hides)

        assertTrue(calls.start("Panel", thread, call(shows = true)))
        drain()
        assertEquals(1, surface.hides)
        assertEquals("DONE 1/1", surface.shown.last())

        val later = Surface()
        AlamosWindow(later).link(calls)
        drain()
        assertEquals(0, later.hides)
        assertEquals("DONE 1/1", later.shown.last())
    }

    @Test
    fun `the window stays when the user opens it again after a run that gave its app to the user`() {
        val runner = PlanRunner(
            HiddenScreens { error("A call step has no screen.") }, NoTestTimers, {}, serial, MemoryPendingTransfers(),
            functions = { _, done ->
                done(FunctionOutcome.Returned("{}"))
                AutoCloseable {}
            },
        )
        val calls = feedOf { _, _, listener ->
            main.execute { listener.onOpened(runner) }
            AutoCloseable {}
        }
        val show = Plan(
            Language.CALL_VERSION,
            listOf(Step.Call(settings, "showPanel", emptyMap(), StepClass.REVERSIBLE, shows = true)),
            PlanGraph(listOf(StepNode("show", null, purpose = "Show the panel"))),
            "Show the panel",
        )
        window.link(calls)
        drain()
        assertTrue(calls.start("Panel", thread, show))
        window.unlink()
        drain()

        window.link(calls)
        drain()

        assertEquals(0, surface.hides)
        assertEquals("DONE 1/1", surface.shown.last())
    }

    @Test
    fun `a window with no feed holds nothing and shows no task`() {
        window.link(null)

        assertFalse(holds)
        assertEquals(listOf("none"), surface.shown)
    }

    @Test
    fun `after unlink the window shows nothing more from the feed`() {
        window.link(feed)
        drain()
        window.unlink()

        feed.start("Wi-Fi", thread, plan("Wi-Fi"))
        drain()

        assertEquals(listOf("none"), surface.shown)
    }

    @Test
    fun `close while Alamos plans the request cancels the planning, clears the task and hides the window`() {
        window.link(feed)
        assertTrue(feed.ask(UserRequest(RequestId(InputSource.VOICE, "turn-1"), "Open Wi-Fi")))
        drain()
        assertEquals("RUNNING 0/0", surface.shown.last())

        window.close()
        drain()
        events!!(TurnEvent.Ended("VOICE:turn-1", TurnEnd.Stopped))
        drain()

        assertEquals(1, cancelled)
        assertEquals(1, surface.hides)
        assertEquals("none", surface.shown.last())
        assertFalse(holds)
    }

    @Test
    fun `stop while Alamos plans the request ends the task stopped and the window keeps it`() {
        window.link(feed)
        feed.ask(UserRequest(RequestId(InputSource.VOICE, "turn-1"), "Open Wi-Fi"))
        drain()

        window.stop()
        events!!(TurnEvent.Ended("VOICE:turn-1", TurnEnd.Stopped))
        drain()

        assertEquals(1, cancelled)
        assertEquals("STOPPED 0/0", surface.shown.last())
        assertTrue(holds)
    }

    @Test
    fun `leaving the window while the card asks for Accept declines the task`() {
        window.link(feed)
        val request = UserRequest(RequestId(InputSource.VOICE, "turn-1"), "Send the draft")
        feed.ask(request)
        drain()
        val send = Plan(
            Language.FIRST_VERSION,
            listOf(Step.Open(settings), Step.Tap(At.Named(Label("Send")), WrittenGoal.Gone(Label("Draft")), StepClass.IRREVERSIBLE)),
        )
        val ends = mutableListOf<TaskEnd>()
        tasks!!.start(AgentTask(request, send, TaskPresentation("Send", "Send the draft."), "call_1"), {}, { ends += it })
        drain()
        assertEquals(TaskStatus.PROPOSED, window.state?.status)

        window.dismiss()
        drain()

        assertEquals(listOf<TaskEnd>(TaskEnd.Declined), ends)
        assertEquals(TaskStatus.STOPPED, window.state?.status)
    }
}
