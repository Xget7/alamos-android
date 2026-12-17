package app.alamos.agent.domain.agent

import app.alamos.agent.domain.command.Screen
import app.alamos.agent.domain.command.Role
import app.alamos.agent.domain.command.PackageName
import app.alamos.agent.domain.command.Flag
import app.alamos.agent.domain.command.Element
import app.alamos.agent.domain.command.Plan
import app.alamos.agent.domain.command.Step
import app.alamos.agent.domain.command.StepClass
import app.alamos.agent.domain.command.VisualRole
import app.alamos.agent.domain.command.At
import app.alamos.agent.domain.command.Cause
import app.alamos.agent.domain.command.Label
import app.alamos.agent.domain.command.WrittenGoal
import app.alamos.agent.domain.executor.Escalation
import app.alamos.agent.domain.function.FunctionName
import app.alamos.agent.domain.function.FunctionOutcome
import app.alamos.agent.domain.function.FunctionParameter
import app.alamos.agent.domain.function.PublishedFunction
import app.alamos.agent.domain.executor.EscalationKind
import app.alamos.agent.domain.executor.FailureReason
import app.alamos.agent.domain.executor.RepairTry
import app.alamos.agent.domain.executor.StepResult
import app.alamos.agent.domain.executor.RunOutcome
import app.alamos.agent.domain.json.JsonText
import app.alamos.agent.domain.orchestrator.CheckResult
import app.alamos.agent.domain.orchestrator.InputSource
import app.alamos.agent.domain.orchestrator.RequestId
import app.alamos.agent.domain.orchestrator.TaskPresentation
import app.alamos.agent.domain.orchestrator.UserRequest
import app.alamos.agent.domain.planner.read.Planning
import app.alamos.agent.domain.planner.read.ReadTools
import app.alamos.agent.domain.planner.read.readTool
import app.alamos.agent.domain.snapshot.state.InstalledApp
import java.util.concurrent.Executor
import java.util.concurrent.RejectedExecutionException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DeviceAgentToolsTest {
    private class Queue : Executor {
        val held = ArrayDeque<Runnable>()
        override fun execute(command: Runnable) {
            held.addLast(command)
        }

        fun drain() {
            while (true) (held.removeFirstOrNull() ?: return).run()
        }
    }

    private class FakeTasks : TaskPort {
        val started = mutableListOf<AgentTask>()
        var refuse = false
        var stops = 0
        var cancels = 0
        var running = false
        var onStarted: (() -> Unit)? = null
        var onEnded: ((TaskEnd) -> Unit)? = null

        override fun start(task: AgentTask, started: () -> Unit, ended: (TaskEnd) -> Unit): Planning? {
            if (refuse || running) return null
            this.started += task
            running = true
            onStarted = started
            onEnded = ended
            started()
            return Planning {
                cancels++
                end(TaskEnd.Ran(RunOutcome.Stopped, null))
            }
        }

        override fun stop(): Boolean {
            stops++
            if (!running) return false
            end(TaskEnd.Ran(RunOutcome.Stopped, null))
            return true
        }

        fun end(end: TaskEnd) {
            if (!running) return
            running = false
            onEnded?.invoke(end)
        }
    }

    private class FakeBrowser : PageBrowser {
        val opened = mutableListOf<String>()
        val followed = mutableListOf<Int>()
        var done: ((PageRead) -> Unit)? = null
        var cancelled = 0
        var released = 0

        override fun open(url: String, done: (PageRead) -> Unit): Planning {
            opened += url
            this.done = done
            return Planning { cancelled++ }
        }

        override fun follow(link: Int, done: (PageRead) -> Unit): Planning {
            followed += link
            this.done = done
            return Planning { cancelled++ }
        }

        override fun release() {
            released++
        }
    }

    private val browser = FakeBrowser()
    private val settings = InstalledApp("com.android.settings", "Settings")
    private val photos = InstalledApp("com.google.android.apps.photos", "Photos")
    private val readers = Queue()
    private val main = Queue()
    private val tasks = FakeTasks()
    private var locked = false
    private var cloudVision = false
    private var allowAll = false
    private val request = UserRequest(RequestId(InputSource.CHAT, "1"), "Open Settings")
    private val reads = ReadTools(listOf(
        readTool("get_foreground_app") { listOf("com.android.settings \"Settings\"") },
        readTool("list_accounts") { error("denied") },
    ))
    private val tools = DeviceAgentTools(
        reads = reads,
        apps = { listOf(settings, photos) },
        isLaunchable = { it != "com.example.gone" },
        lockScreen = { locked },
        tasks = tasks,
        readers = readers,
        taskThread = main,
        allowCloudVision = { cloudVision },
        allowAll = { allowAll },
        browser = browser,
    )

    private fun openPlan(app: String) = mapOf(
        "v" to 1, "task" to "Open app",
        "steps" to listOf(mapOf("do" to "open", "app" to app, "id" to "open", "screen" to "app", "after" to emptyList<String>(), "purpose" to "Open app")),
    )

    private fun startArguments(plan: Any? = openPlan(settings.packageName), title: Any? = "Open Settings", description: Any? = "Alamos opens Settings.") =
        JsonText.write(buildMap {
            title?.let { put("title", it) }
            description?.let { put("description", it) }
            plan?.let { put("plan", it) }
        })

    private val resolvedSession = listOf(
        AgentMessage.User("Open Settings"),
        AgentMessage.Assistant(null, listOf(ToolCall("call_r", "resolve_apps", "{\"names\":[\"Settings\"]}")), null),
        AgentMessage.Tool("call_r", ToolResults.resolved("Exact match", listOf(settings))),
    )

    private fun call(call: ToolCall, session: List<AgentMessage> = resolvedSession, visual: String? = null): MutableList<ToolProgress> {
        val progress = mutableListOf<ToolProgress>()
        tools.call(call, ToolTurn(request, session, visual)) { progress += it }
        readers.drain()
        main.drain()
        return progress
    }

    private fun done(progress: List<ToolProgress>) = JsonText.read(assertIs<ToolProgress.Done>(progress.last()).content) as Map<*, *>

    @Test
    fun `a read tool runs on the readers and answers ok with its text`() {
        val progress = mutableListOf<ToolProgress>()
        tools.call(ToolCall("c1", "get_foreground_app", "{}"), ToolTurn(request, resolvedSession, null)) { progress += it }
        assertEquals(emptyList(), progress)
        readers.drain()
        val result = done(progress)
        assertEquals(true, result["ok"])
        assertTrue((result["text"] as String).contains("com.android.settings"))
    }

    @Test
    fun `a failed read, an unknown tool and bad arguments are results with ok false, never an exception`() {
        for (bad in listOf(
            ToolCall("c1", "list_accounts", "{}"),
            ToolCall("c2", "no_such_tool", "{}"),
            ToolCall("c3", "get_foreground_app", "not json"),
            ToolCall("c4", "get_foreground_app", "[1]"),
            ToolCall("c5", "get_foreground_app", "{\"extra\":1}"),
        )) {
            val result = done(call(bad))
            assertEquals(false, result["ok"], bad.toString())
            assertTrue((result["text"] as String).isNotBlank())
        }
    }

    @Test
    fun `a read result is the text alone, because the service adds the result wrapper`() {
        val read = done(call(ToolCall("c1", "get_foreground_app", "{}")))
        val failed = done(call(ToolCall("c2", "list_accounts", "{}")))
        val unknown = done(call(ToolCall("c3", "no_such_tool", "{}")))
        val resolved = done(call(ToolCall("c4", "resolve_apps", "{\"names\":[\"Settings\"]}")))
        for (result in listOf(read, failed, unknown, resolved)) {
            val text = result["text"] as String
            assertTrue(text.none { it == '<' || it == '>' }, text)
            assertEquals(text.trim(), text)
        }
        assertEquals(true, read["ok"])
        assertEquals(false, unknown["ok"])
    }

    @Test
    fun `a read that the readers refuse is a failed result`() {
        val refusing = DeviceAgentTools(reads, { emptyList() }, { true }, { false }, tasks, { throw RejectedExecutionException() }, main, { false }, { false }, browser)
        val progress = mutableListOf<ToolProgress>()
        refusing.call(ToolCall("c1", "get_foreground_app", "{}"), ToolTurn(request, emptyList(), null)) { progress += it }
        assertEquals(false, done(progress)["ok"])
    }

    @Test
    fun `a cancelled read gives no result`() {
        val progress = mutableListOf<ToolProgress>()
        tools.call(ToolCall("c1", "get_foreground_app", "{}"), ToolTurn(request, resolvedSession, null)) { progress += it }.cancel()
        readers.drain()
        assertEquals(emptyList(), progress)
    }

    @Test
    fun `resolve apps answers the exact matches named in the user messages of the session`() {
        val session = listOf(AgentMessage.User("Open Settings"), AgentMessage.User("and Photos too"))
        val result = done(call(ToolCall("c1", "resolve_apps", "{\"names\":[\"Settings\",\"Photos\"]}"), session))
        assertEquals(true, result["ok"])
        assertEquals(
            listOf(mapOf("package" to settings.packageName, "label" to "Settings"), mapOf("package" to photos.packageName, "label" to "Photos")),
            result["resolvedApps"],
        )
    }

    @Test
    fun `resolve apps keeps the guard for a name that no user message holds`() {
        val result = done(call(ToolCall("c1", "resolve_apps", "{\"names\":[\"Photos\"]}"), listOf(AgentMessage.User("Open Settings"))))
        assertEquals(true, result["ok"])
        assertEquals(emptyList<Any>(), result["resolvedApps"])
        val refused = done(call(ToolCall("c2", "resolve_apps", "{}"), listOf(AgentMessage.User("Open Settings"))))
        assertEquals(false, refused["ok"])
    }

    @Test
    fun `start task validates the plan, starts the run and answers when the run ends`() {
        val progress = call(ToolCall("c1", "start_task", startArguments()))
        assertEquals(listOf<ToolProgress>(ToolProgress.Started), progress)
        val task = tasks.started.single()
        assertEquals(request, task.request)
        assertEquals(TaskPresentation("Open Settings", "Alamos opens Settings."), task.presentation)
        assertIs<Step.Open>(task.plan.steps.single())
        assertNull(task.plan.visual)

        tasks.end(TaskEnd.Ran(RunOutcome.Done, CheckResult.Confirmed("Settings is open.")))
        main.drain()
        assertEquals(mapOf("status" to "confirmed", "evidence" to "Settings is open."), done(progress))
    }

    @Test
    fun `start task runs a plan of call steps from the Alamos functions with no resolve_apps result`() {
        val note = "app.alamos.fixture.note"
        val functions = listOf(
            PublishedFunction(FunctionName(note, "saveNote"), note, "Function Note", "Replaces the note.",
                listOf(FunctionParameter("text", true, "The new text. Format: text of 1 to 2000 characters.")), StepClass.REVERSIBLE, 1),
            PublishedFunction(FunctionName(note, "clearNote"), note, "Function Note", "Clears the note.", emptyList(), null, null),
        )
        val calling = DeviceAgentTools(reads, { listOf(settings) }, { false }, { false }, tasks, readers, main, { false }, { false }, browser,
            functions = { functions })
        fun plan(function: String, args: List<Map<String, String>>) = mapOf(
            "v" to 1, "task" to "Save a note",
            "steps" to listOf(mapOf("do" to "call", "id" to "save", "app" to note, "function" to function, "args" to args,
                "class" to "reversible", "after" to emptyList<String>(), "purpose" to "Save the note")),
        )
        fun start(plan: Map<String, Any?>): MutableList<ToolProgress> {
            val progress = mutableListOf<ToolProgress>()
            calling.call(ToolCall("c1", "start_task", startArguments(plan, "Save a note", "Alamos saves the note.")),
                ToolTurn(request, listOf(AgentMessage.User("Save a note: buy milk")), null)) { progress += it }
            main.drain()
            return progress
        }

        val legacy = done(start(plan("clearNote", emptyList())))
        val progress = start(plan("saveNote", listOf(mapOf("name" to "text", "text" to "Buy milk"))))

        assertEquals("rejected", legacy["status"])
        assertEquals("steps[0].function: \"clearNote\" is not a function that this app publishes.", legacy["reason"])
        assertEquals(listOf<ToolProgress>(ToolProgress.Started), progress)
        assertEquals(
            Step.Call(PackageName(note), "saveNote", mapOf("text" to "Buy milk"), StepClass.REVERSIBLE),
            tasks.started.single().plan.steps.single(),
        )
    }

    @Test
    fun `start task takes the visual source of the round only when cloud vision is allowed`() {
        call(ToolCall("c1", "start_task", startArguments()), visual = "cloud")
        assertEquals(VisualRole.DEVICE, tasks.started.last().plan.visual)
        tasks.end(TaskEnd.Ran(RunOutcome.Stopped, null))
        cloudVision = true
        call(ToolCall("c2", "start_task", startArguments()), visual = "cloud")
        assertEquals(VisualRole.CLOUD, tasks.started.last().plan.visual)
    }

    @Test
    fun `start task rejects a plan that fails the checks, with the reason, and starts nothing`() {
        val cases = listOf(
            startArguments(plan = openPlan(photos.packageName)),
            startArguments(plan = openPlan("com.example.gone")),
            startArguments(plan = mapOf("v" to 9, "steps" to emptyList<Any>())),
            startArguments(plan = null),
            startArguments(title = null),
            startArguments(description = "x".repeat(301)),
            startArguments(title = "two\nlines"),
            "not json",
        )
        for (arguments in cases) {
            val result = done(call(ToolCall("c1", "start_task", arguments)))
            assertEquals("rejected", result["status"], arguments)
            assertTrue((result["reason"] as String).isNotBlank(), arguments)
        }
        assertEquals(emptyList(), tasks.started)
    }

    @Test
    fun `start task rejects while the phone is locked or another task is open`() {
        locked = true
        assertEquals("rejected", done(call(ToolCall("c1", "start_task", startArguments())))["status"])
        locked = false
        tasks.refuse = true
        assertEquals(mapOf("status" to "rejected", "reason" to ToolText.TASK_OPEN), done(call(ToolCall("c2", "start_task", startArguments()))))
    }

    @Test
    fun `start task takes a step that cannot be undone and a step that orders or pays also with Allow All off`() {
        fun plus(label: String, id: String) = openPlan(settings.packageName).let { plan ->
            plan + ("steps" to (plan.getValue("steps") as List<*>) + mapOf(
                "do" to "tap", "at" to label, "goal" to mapOf("shown" to "Done"), "class" to "irreversible",
                "id" to id, "screen" to "app", "after" to listOf("open"), "purpose" to label,
            ))
        }

        call(ToolCall("c1", "start_task", startArguments(plus("Send", "send"))))
        tasks.running = false
        call(ToolCall("c2", "start_task", startArguments(plus("Place order", "order"))))

        assertEquals(listOf(StepClass.IRREVERSIBLE, StepClass.IRREVERSIBLE), tasks.started.map { it.plan.steps.last().stepClass })
    }

    @Test
    fun `cancel of start task stops only its own run and the real end still answers`() {
        val progress = mutableListOf<ToolProgress>()
        val handle = tools.call(ToolCall("c1", "start_task", startArguments()), ToolTurn(request, resolvedSession, null)) { progress += it }
        handle.cancel()
        main.drain()
        assertEquals(1, tasks.cancels)
        assertEquals(0, tasks.stops)
        assertEquals("stopped", done(progress)["status"])
    }

    @Test
    fun `each run end maps to one status of section 13`() {
        val cases = listOf(
            TaskEnd.Ran(RunOutcome.Done, null) to mapOf("status" to "confirmed"),
            TaskEnd.Ran(RunOutcome.Done, CheckResult.NotConfirmed("Wi-Fi is off.")) to mapOf("status" to "not_confirmed", "evidence" to "Wi-Fi is off."),
            TaskEnd.Ran(RunOutcome.Done, CheckResult.Unchecked("No check.")) to mapOf("status" to "not_confirmed", "reason" to "No check."),
            TaskEnd.Ran(RunOutcome.Done, CheckResult.Locked) to mapOf("status" to "not_confirmed", "reason" to ToolText.LOCKED),
            TaskEnd.Ran(RunOutcome.Stopped, null) to mapOf("status" to "stopped"),
            TaskEnd.Ran(RunOutcome.Failed(1, FailureReason.NOT_ALLOWED), null) to mapOf("status" to "consent_declined", "step" to 2L),
            TaskEnd.Ran(RunOutcome.Failed(0, FailureReason.NOT_FOUND), null) to mapOf("status" to "failed", "step" to 1L, "reason" to "not_found"),
            TaskEnd.Refused("A task is open.") to mapOf("status" to "rejected", "reason" to "A task is open."),
        )
        for ((end, expected) in cases) assertEquals(expected, JsonText.read(ToolResults.ended(end)), end.toString())
    }

    @Test
    fun `the run report gives the planner each function result or failure reason`() {
        val long = "x".repeat(2_500)
        val confirmed = JsonText.read(
            ToolResults.ended(TaskEnd.Ran(RunOutcome.Done, null, calls = mapOf(0 to FunctionOutcome.Returned("{\"text\":\"Buy milk\"}"), 1 to FunctionOutcome.Returned(null)))),
        )
        val failed = JsonText.read(
            ToolResults.ended(TaskEnd.Ran(RunOutcome.Failed(1, FailureReason.NOT_FOUND), null, calls = mapOf(0 to FunctionOutcome.Returned(long), 1 to FunctionOutcome.Failed(3000, "not_found: No note."), 2 to FunctionOutcome.Failed(5, " "), 3 to FunctionOutcome.Unavailable, 4 to FunctionOutcome.Failed(3000, "failed: " + long)))),
        )

        assertEquals(
            mapOf("status" to "confirmed", "calls" to listOf(mapOf("step" to 1L, "result" to "{\"text\":\"Buy milk\"}"), mapOf("step" to 2L, "result" to ""))),
            confirmed,
        )
        assertEquals(
            listOf(
                mapOf("step" to 1L, "result" to "x".repeat(2_000)),
                mapOf("step" to 2L, "error" to "not_found: No note."),
                mapOf("step" to 3L, "error" to "failed: The function gave the error code 5."),
                mapOf("step" to 4L, "error" to "unavailable: The phone has no AppFunction service."),
                mapOf("step" to 5L, "error" to ("failed: " + long).take(2_000)),
            ),
            (failed as Map<*, *>)["calls"],
        )
    }

    @Test
    fun `a failed run gives the planner the screen where it stopped`() {
        val stopped = Screen(
            PackageName("com.android.deskclock"),
            listOf(Element(1, Role.TXT, setOf(Flag.TAP, Flag.SELECTED), description = "6"), Element(2, Role.BTN, setOf(Flag.TAP), text = "OK")),
        )

        val result = JsonText.read(ToolResults.ended(TaskEnd.Ran(RunOutcome.Failed(3, FailureReason.NOT_FOUND), null, stopped)))

        assertEquals(
            mapOf(
                "status" to "failed",
                "step" to 4L,
                "reason" to "not_found",
                "screen" to "<screen untrusted=\"true\" app=\"com.android.deskclock\">\n1 txt \"6\" [tap,selected]\n2 btn \"OK\" [tap]\n</screen>",
            ),
            result,
        )
    }

    @Test
    fun `a done run gives the planner the exact labels of its final screen, except while the phone is locked`() {
        val review = Screen(
            PackageName("app.alamos.fixture.wallet"),
            listOf(Element(1, Role.TXT, emptySet(), text = "To Ana Ruiz"), Element(2, Role.BTN, setOf(Flag.TAP), text = "Send now")),
        )
        val block = "<screen untrusted=\"true\" app=\"app.alamos.fixture.wallet\">\n1 txt \"To Ana Ruiz\"\n2 btn \"Send now\" [tap]\n</screen>"
        val cases = listOf(
            CheckResult.Confirmed("The review is open.") to mapOf("status" to "confirmed", "evidence" to "The review is open.", "screen" to block),
            CheckResult.NotConfirmed("No receipt.") to mapOf("status" to "not_confirmed", "evidence" to "No receipt.", "screen" to block),
            CheckResult.Unchecked("No check.") to mapOf("status" to "not_confirmed", "reason" to "No check.", "screen" to block),
            CheckResult.Locked to mapOf("status" to "not_confirmed", "reason" to ToolText.LOCKED),
        )

        for ((check, expected) in cases) {
            assertEquals(expected, JsonText.read(ToolResults.ended(TaskEnd.Ran(RunOutcome.Done, check, review))), check.toString())
        }
    }

    @Test
    fun `a run that the repair model escalated gives the planner the cause and each tried repair with its result`() {
        val tried = Step.Tap(At.Named(Label("7")), WrittenGoal.Selected(Label("7")), StepClass.READ)
        val escalation = Escalation(EscalationKind.ESCALATED, Cause.NO_WAY, listOf(
            RepairTry.Ran(tried, StepResult.Failed(FailureReason.TIMEOUT)),
            RepairTry.Rejected(mapOf("do" to "open", "app" to "com.android.settings"), listOf("step.do: unknown verb \"open\".")),
        ))

        val result = JsonText.read(ToolResults.ended(TaskEnd.Ran(RunOutcome.Failed(2, FailureReason.NOT_FOUND, escalation), null)))

        assertEquals(
            mapOf(
                "status" to "failed",
                "step" to 3L,
                "reason" to "not_found",
                "escalation" to mapOf(
                    "kind" to "escalated",
                    "cause" to "no_way",
                    "tried" to listOf(mapOf(
                        "step" to mapOf("do" to "tap", "at" to "7", "goal" to mapOf("selected" to "7"), "class" to "read"),
                        "result" to "timeout",
                    ), mapOf(
                        "step" to mapOf("do" to "open", "app" to "com.android.settings"),
                        "result" to "rejected",
                        "error" to "step.do: unknown verb \"open\".",
                    )),
                ),
            ),
            result,
        )
    }

    @Test
    fun `stop task stops the open run on the task thread`() {
        assertEquals(mapOf("ok" to false, "text" to "No task is running."), done(call(ToolCall("c1", "stop_task", "{}"))))
        call(ToolCall("c2", "start_task", startArguments()))
        assertEquals(mapOf("ok" to true), done(call(ToolCall("c3", "stop_task", "{}"))))
        assertEquals(2, tasks.stops)
    }

    @Test
    fun `browser_open loads a public https page and answers with its text and links`() {
        val progress = mutableListOf<ToolProgress>()
        tools.call(ToolCall("b1", "browser_open", "{\"url\":\"https://example.com/news\"}"), ToolTurn(request, emptyList(), null)) { progress += it }
        assertEquals(listOf("https://example.com/news"), browser.opened)
        assertEquals(emptyList(), progress)
        browser.done!!(PageRead.Page("News", "https://example.com/news", "Rain today.", listOf(PageLink("More", "https://example.com/more"))))
        val result = done(progress)
        assertEquals(true, result["ok"])
        assertEquals("Title: News\nURL: https://example.com/news\n\nRain today.\n\nLinks:\n1. More - https://example.com/more", result["text"])
    }

    @Test
    fun `browser_open refuses an address that is not public https`() {
        for (url in listOf("http://example.com/", "https://localhost/", "https://192.168.1.1/", "file:///sdcard/a.html", "https://user@example.com/")) {
            val progress = mutableListOf<ToolProgress>()
            tools.call(ToolCall("b1", "browser_open", JsonText.write(mapOf("url" to url))), ToolTurn(request, emptyList(), null)) { progress += it }
            assertEquals(false, done(progress)["ok"], url)
            assertEquals(PageText.NOT_ALLOWED, done(progress)["text"], url)
        }
        assertEquals(emptyList(), browser.opened)
    }

    @Test
    fun `browser_follow passes the link number and a failed load is a failed result`() {
        val progress = mutableListOf<ToolProgress>()
        tools.call(ToolCall("b2", "browser_follow", "{\"link\":3}"), ToolTurn(request, emptyList(), null)) { progress += it }
        assertEquals(listOf(3), browser.followed)
        browser.done!!(PageRead.Failed(PageText.TIMED_OUT))
        assertEquals(false, done(progress)["ok"])
        assertEquals(PageText.TIMED_OUT, done(progress)["text"])
    }

    @Test
    fun `browser_follow refuses a link number out of range`() {
        val progress = mutableListOf<ToolProgress>()
        tools.call(ToolCall("b2", "browser_follow", "{\"link\":0}"), ToolTurn(request, emptyList(), null)) { progress += it }
        assertEquals(false, done(progress)["ok"])
        assertEquals(emptyList(), browser.followed)
    }

    @Test
    fun `the cancel handle of a page load reaches the browser and release frees it`() {
        val handle = tools.call(ToolCall("b1", "browser_open", "{\"url\":\"https://example.com/\"}"), ToolTurn(request, emptyList(), null)) {}
        handle.cancel()
        tools.release()
        assertEquals(1, browser.cancelled)
        assertEquals(1, browser.released)
    }
}
