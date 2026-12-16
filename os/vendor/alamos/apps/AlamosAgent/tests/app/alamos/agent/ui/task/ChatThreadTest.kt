package app.alamos.agent.ui.task

import app.alamos.agent.domain.agent.AgentMessage
import app.alamos.agent.domain.agent.PageLink
import app.alamos.agent.domain.agent.PageRead
import app.alamos.agent.domain.agent.SearchActivity
import app.alamos.agent.domain.agent.SearchStatus
import app.alamos.agent.domain.agent.TaskResultStatus
import app.alamos.agent.domain.agent.ToolCall
import app.alamos.agent.domain.agent.ToolResults
import app.alamos.agent.domain.agent.ToolText
import app.alamos.agent.domain.agent.WebSource
import app.alamos.task.ActivityKind
import app.alamos.task.ActivityState
import app.alamos.task.Message
import app.alamos.task.WorkSpan
import app.alamos.task.ReadReceipt
import app.alamos.task.ToolActivity
import app.alamos.task.WebActivity
import app.alamos.task.WebKind
import app.alamos.task.WebLink
import app.alamos.task.WebState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ChatThreadTest {
    @Test
    fun `text deltas grow one message, and the next round starts a new message`() {
        val thread = ChatThread()
        thread.user("Turn on Wi-Fi")
        thread.write("I will ")
        thread.write("turn it on.")

        assertTrue(thread.streaming)
        assertEquals(listOf(Message(true, "Turn on Wi-Fi"), Message(false, "I will turn it on.")), thread.shown)

        thread.settle()
        thread.write("Wi-Fi is on.")
        thread.settle()

        assertFalse(thread.streaming)
        assertEquals(
            listOf(Message(true, "Turn on Wi-Fi"), Message(false, "I will turn it on."), Message(false, "Wi-Fi is on.")),
            thread.shown,
        )
    }

    @Test
    fun `a round with no text and blank deltas add no message`() {
        val thread = ChatThread()
        thread.user("Is Wi-Fi on?")
        thread.write("\n ")
        thread.settle()
        thread.settle()

        assertEquals(listOf(Message(true, "Is Wi-Fi on?")), thread.shown)
    }

    @Test
    fun `a user message closes the text that streams`() {
        val thread = ChatThread()
        thread.user("Open Wi-Fi")
        thread.write("Opening")
        thread.user("Stop")

        assertEquals(listOf("Open Wi-Fi", "Opening", "Stop"), thread.shown.map { it.text })
        assertFalse(thread.streaming)
    }

    @Test
    fun `a stored session shows the user and assistant text and the tool outcome`() {
        val call = ToolCall("call_1", "start_task", "{}")
        val session = listOf(
            AgentMessage.User("Open Settings"),
            AgentMessage.Assistant(null, listOf(call), "a1.state"),
            AgentMessage.Tool("call_1", "{\"status\":\"confirmed\"}"),
            AgentMessage.RunReport("{\"status\":\"confirmed\"}"),
            AgentMessage.Assistant(" Settings is open. ", emptyList(), null),
        )

        assertEquals(listOf(Message(true, "Open Settings"), Message(false, "", listOf(app.alamos.task.ToolActivity("call_1", "start_task", kind = app.alamos.task.ActivityKind.TASK_START, state = app.alamos.task.ActivityState.DONE, detail = "start_task\nconfirmed"))), Message(false, "Settings is open.")), ChatThread.of(session).map { it.copy(key = "") })
    }

    @Test
    fun `a stored task that continued after its turn has the result of its report, and stopped with no report`() {
        val running = listOf(
            AgentMessage.User("Open Settings"),
            AgentMessage.Assistant(null, listOf(ToolCall("call_1", "start_task", "{}")), null),
            AgentMessage.Tool("call_1", ToolResults.task(TaskResultStatus.RUNNING)),
            AgentMessage.User("Is it done?"),
            AgentMessage.Assistant("Not yet.", emptyList(), null),
        )
        fun row(session: List<AgentMessage>) = ChatThread.of(session).flatMap { it.tools }.single()

        val failed = row(running + AgentMessage.RunReport(ToolResults.task(TaskResultStatus.FAILED)))
        assertEquals(ActivityState.FAILED, failed.state)
        assertEquals("start_task\nfailed", failed.detail)
        assertEquals(ActivityState.STOPPED, row(running).state)
    }

    @Test
    fun `a task that its check did not confirm does not show as done`() {
        val thread = ChatThread()
        thread.tools(listOf(ToolCall("t1", "start_task", "{}")))
        thread.result(AgentMessage.Tool("t1", ToolResults.task(TaskResultStatus.NOT_CONFIRMED)))
        thread.end(stopped = false, replied = true)

        assertEquals(ActivityState.NOT_CONFIRMED, thread.messages.single().tools.single().state)
    }

    @Test
    fun `reset replaces the thread and drops the text that streams`() {
        val thread = ChatThread()
        thread.user("Hello")
        thread.write("Hi")
        thread.reset(listOf(Message(true, "Open Wi-Fi")))

        assertEquals(listOf(Message(true, "Open Wi-Fi")), thread.shown)
        assertFalse(thread.streaming)
    }

    @Test
    fun `the read receipt names the last message of the user and stays there until the next one is received`() {
        val thread = ChatThread()
        thread.user("Hello")
        assertNull(thread.read)

        thread.received(1_000)
        thread.write("Hi")
        thread.settle()
        thread.user("Open Wi-Fi")

        assertEquals(ReadReceipt(0, 1_000), thread.read)

        thread.received(2_000)

        assertEquals(ReadReceipt(2, 2_000), thread.read)
    }

    @Test
    fun `reset keeps a read receipt only for a message of the user in the new thread`() {
        val thread = ChatThread()
        thread.user("Hello")
        thread.received(1_000)

        thread.reset(listOf(Message(true, "Open Wi-Fi"), Message(false, "Done.")), ReadReceipt(0, 3_000))
        assertEquals(ReadReceipt(0, 3_000), thread.read)

        thread.reset(listOf(Message(true, "Open Wi-Fi"), Message(false, "Done.")), ReadReceipt(1, 3_000))
        assertNull(thread.read)

        thread.reset(emptyList())
        assertNull(thread.read)
    }

    @Test
    fun `each call has its own row with a stable key, a kind and its result`() {
        val thread = ChatThread()
        thread.user("Open the browser", at = 1_000)
        thread.tools(listOf(ToolCall("c1", "get_default_apps", "{}")))
        val first = thread.messages.last()
        thread.result(AgentMessage.Tool("c1", ToolResults.read(true, "Browser: app.vanadium.browser")))
        thread.tools(listOf(ToolCall("c2", "resolve_apps", "{\"names\":[\"app.vanadium.browser\"]}")))

        val rows = thread.messages.filter { it.tools.isNotEmpty() }
        assertEquals(listOf("c:c1", "c:c2"), rows.map { it.key })
        assertEquals(first.key, rows.first().key)
        assertEquals(
            ToolActivity("c1", "get_default_apps", kind = ActivityKind.DEFAULT_APPS, state = ActivityState.DONE, detail = "get_default_apps\nBrowser: app.vanadium.browser"),
            rows.first().tools.single(),
        )
        assertEquals(ActivityKind.APPS_FIND, rows.last().tools.single().kind)
        assertEquals(ActivityState.RUNNING, rows.last().tools.single().state)
        assertEquals("resolve_apps\n{\"names\":[\"app.vanadium.browser\"]}", rows.last().tools.single().detail)
    }

    @Test
    fun `a refused call fails and a call that the user stopped shows stopped`() {
        val thread = ChatThread()
        thread.tools(listOf(ToolCall("c1", "resolve_apps", "{}"), ToolCall("c2", "list_accounts", "{}"), ToolCall("c3", "get_last_location", "{}")))
        thread.result(AgentMessage.Tool("c1", ToolResults.read(false, "Not authorized.")))
        thread.result(AgentMessage.Tool("c2", ToolResults.read(false, ToolText.STOPPED_BY_USER)))
        thread.end(stopped = true)

        assertEquals(
            listOf(ActivityState.FAILED, ActivityState.STOPPED, ActivityState.STOPPED),
            thread.messages.map { it.tools.single().state },
        )
    }

    @Test
    fun `a task that the user declines shows stopped, not failed`() {
        val thread = ChatThread()
        thread.tools(listOf(ToolCall("t1", "start_task", "{}")))
        thread.result(AgentMessage.Tool("t1", ToolResults.task(TaskResultStatus.CONSENT_DECLINED)))
        thread.end(stopped = false, replied = true)

        assertEquals(ActivityState.STOPPED, thread.messages.single().tools.single().state)
    }

    @Test
    fun `the work span starts at the request and ends one time with the turn`() {
        val thread = ChatThread()
        thread.user("Hello", at = 1_000)
        assertEquals(WorkSpan(1_000), thread.messages[1].work)

        thread.write("Hi")
        thread.end(stopped = false, at = 3_000, replied = true)
        thread.end(stopped = false, at = 9_000, replied = true)
        assertEquals(WorkSpan(1_000, 3_000), thread.messages[1].work)

        thread.user("More", at = 10_000)
        assertEquals(listOf(WorkSpan(1_000, 3_000), WorkSpan(10_000)), thread.messages.mapNotNull { it.work })
        assertEquals(thread.messages.map { it.key }.distinct().size, thread.messages.size)
    }

    @Test
    fun `text that streams keeps one key when it settles`() {
        val thread = ChatThread()
        thread.user("Hello")
        thread.write("Hi")
        val streaming = thread.messages.last().key
        thread.write(" there")
        thread.settle()
        assertEquals(streaming, thread.messages.last().key)
        assertTrue(streaming.isNotEmpty())
    }

    @Test
    fun `a stored session has no work span because its times are not stored`() {
        val session = listOf(AgentMessage.User("Hello"), AgentMessage.Assistant("Hi", emptyList(), null))
        assertTrue(ChatThread.of(session).none { it.work != null })
    }

    private val ChatThread.shown get() = messages.map { it.copy(key = "") }

    private fun web(id: String, name: String, web: WebActivity) = Message(false, "", listOf(ToolActivity(id, name, web = web)))

    @Test
    fun `a search shows one row that changes from running to done with its sources`() {
        val thread = ChatThread()
        thread.user("News today?")
        thread.search(SearchActivity("s1", SearchStatus.STARTED, "news today"))
        assertEquals(web("s1", "web_search", WebActivity(WebKind.SEARCH, WebState.RUNNING, "news today")), thread.shown.last())

        thread.search(SearchActivity("s1", SearchStatus.DONE, "", listOf(WebSource("Paper", "https://paper.example/a"))))
        thread.write("Rain.")

        assertEquals(
            listOf(
                Message(true, "News today?"),
                web("s1", "web_search", WebActivity(WebKind.SEARCH, WebState.DONE, "news today", listOf(WebLink("Paper", "https://paper.example/a")))),
                Message(false, "Rain."),
            ),
            thread.shown,
        )
    }

    @Test
    fun `a failed search keeps its query and shows the failed state`() {
        val thread = ChatThread()
        thread.search(SearchActivity("s1", SearchStatus.STARTED, "news"))
        thread.search(SearchActivity("s1", SearchStatus.FAILED))
        assertEquals(listOf(web("s1", "web_search", WebActivity(WebKind.SEARCH, WebState.FAILED, "news"))), thread.shown)
    }

    @Test
    fun `text before a search stays above the search row`() {
        val thread = ChatThread()
        thread.write("One moment.")
        thread.search(SearchActivity("s1", SearchStatus.STARTED, "news"))
        assertEquals(Message(false, "One moment."), thread.shown.first())
        assertEquals(2, thread.shown.size)
    }

    @Test
    fun `a page call has its own row apart from other tools and the result gives the source`() {
        val thread = ChatThread()
        thread.tools(listOf(ToolCall("c1", "get_foreground_app", "{}"), ToolCall("b1", "browser_open", "{\"url\":\"https://example.com/a\"}")))
        assertEquals(
            listOf(
                Message(false, "", listOf(ToolActivity("c1", "get_foreground_app", kind = ActivityKind.FOREGROUND_APP, detail = "get_foreground_app"))),
                web("b1", "browser_open", WebActivity(WebKind.PAGE, WebState.RUNNING, "https://example.com/a")),
            ),
            thread.shown,
        )

        val page = PageRead.Page("Example", "https://example.com/b", "Body", listOf(PageLink("Next", "https://example.com/c")))
        thread.result(AgentMessage.Tool("b1", ToolResults.page(page)))

        assertEquals(
            web("b1", "browser_open", WebActivity(WebKind.PAGE, WebState.DONE, "https://example.com/b", listOf(WebLink("Example", "https://example.com/b")))),
            thread.shown.last(),
        )
    }

    @Test
    fun `a page that does not load ends its row as failed`() {
        val thread = ChatThread()
        thread.tools(listOf(ToolCall("b1", "browser_follow", "{\"link\":2}")))
        thread.result(AgentMessage.Tool("b1", ToolResults.page(PageRead.Failed("The page did not load in time."))))
        assertEquals(listOf(web("b1", "browser_follow", WebActivity(WebKind.PAGE, WebState.FAILED))), thread.shown)
    }

    @Test
    fun `a page load that the user stops ends its row as stopped`() {
        val call = ToolCall("b1", "browser_open", "{\"url\":\"https://example.com/\"}")
        val thread = ChatThread()
        thread.tools(listOf(call))
        thread.result(AgentMessage.Tool("b1", ToolResults.stoppedByUser(call)))
        thread.end(stopped = true)
        assertEquals(
            listOf(web("b1", "browser_open", WebActivity(WebKind.PAGE, WebState.STOPPED, "https://example.com/"))),
            thread.shown,
        )
    }

    @Test
    fun `the end of a turn ends each running row`() {
        val stopped = ChatThread()
        stopped.tools(listOf(ToolCall("b1", "browser_open", "{\"url\":\"https://example.com/\"}")))
        stopped.search(SearchActivity("s1", SearchStatus.STARTED, "news"))
        stopped.end(stopped = true)
        assertEquals(listOf(WebState.STOPPED, WebState.STOPPED), stopped.messages.map { it.tools.single().web!!.state })

        val failed = ChatThread()
        failed.search(SearchActivity("s1", SearchStatus.STARTED, "news"))
        failed.search(SearchActivity("s2", SearchStatus.DONE, "more"))
        failed.end(stopped = false)
        assertEquals(listOf(WebState.FAILED, WebState.DONE), failed.messages.map { it.tools.single().web!!.state })
    }

    @Test
    fun `a stored session shows its searches before the answer`() {
        val search = SearchActivity("s1", SearchStatus.DONE, "news", listOf(WebSource("Paper", "https://paper.example/a")))
        val session = listOf(AgentMessage.User("News?"), AgentMessage.Assistant("Rain.", emptyList(), "state", listOf(search)))
        assertEquals(
            listOf(
                Message(true, "News?"),
                web("s1", "web_search", WebActivity(WebKind.SEARCH, WebState.DONE, "news", listOf(WebLink("Paper", "https://paper.example/a")))),
                Message(false, "Rain."),
            ),
            ChatThread.of(session).map { it.copy(key = "") },
        )
    }

    @Test
    fun `a search that has no result when a tool call arrives leaves no row`() {
        val thread = ChatThread()
        thread.search(SearchActivity("s1", SearchStatus.STARTED, "news"))
        thread.search(SearchActivity("s2", SearchStatus.DONE, "weather"))
        thread.tools(listOf(ToolCall("b1", "browser_open", "{\"url\":\"https://example.com/\"}")))
        assertEquals(listOf("s2", "b1"), thread.shown.map { it.tools.single().id })
    }

    @Test
    fun `a search of a new user message gets its own row when an earlier row has the same ID`() {
        val thread = ChatThread()
        thread.user("News?")
        thread.search(SearchActivity("s1", SearchStatus.FAILED, "news"))
        thread.user("News now?")
        thread.search(SearchActivity("s1", SearchStatus.STARTED, "news now"))
        assertEquals(listOf(WebState.FAILED, WebState.RUNNING), thread.shown.filter { it.tools.isNotEmpty() }.map { it.tools.single().web!!.state })
    }
}
