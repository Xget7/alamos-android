package app.alamos.agent.domain.agent

import app.alamos.agent.domain.command.StepClass
import app.alamos.agent.domain.function.FunctionName
import app.alamos.agent.domain.function.PublishedFunction
import app.alamos.agent.domain.json.JsonText
import app.alamos.agent.domain.orchestrator.InputSource
import app.alamos.agent.domain.orchestrator.RequestId
import app.alamos.agent.domain.orchestrator.ServiceMessages
import app.alamos.agent.domain.orchestrator.UserRequest
import app.alamos.agent.domain.planner.read.Planning
import java.util.concurrent.Executor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class AgentTurnLoopTest {
    private class Queue : Executor {
        private val held = ArrayDeque<Runnable>()
        override fun execute(command: Runnable) {
            held.addLast(command)
        }

        fun drain() {
            while (true) (held.removeFirstOrNull() ?: return).run()
        }
    }

    private class FakeLink : TurnStreamPost {
        val bodies = mutableListOf<Map<String, Any?>>()
        val signals = mutableListOf<(StreamSignal) -> Unit>()
        val cancelled = mutableListOf<Int>()

        override fun stream(body: Map<String, Any?>, signal: (StreamSignal) -> Unit): Planning {
            val index = bodies.size
            bodies += body
            signals += signal
            return Planning { cancelled += index }
        }

        fun requestId(stream: Int) = bodies[stream]["requestId"] as String

        @Suppress("UNCHECKED_CAST")
        fun messages(stream: Int) = (bodies[stream]["messages"] as List<Any?>).map { AgentWire.readMessage(it)!! }
    }

    private class Pending(val call: ToolCall, val turn: ToolTurn, val progress: (ToolProgress) -> Unit) {
        var cancelled = false
    }

    private class FakeTools : AgentTools {
        val calls = mutableListOf<Pending>()

        override fun call(call: ToolCall, turn: ToolTurn, progress: (ToolProgress) -> Unit): Planning {
            val pending = Pending(call, turn, progress)
            calls += pending
            return Planning { pending.cancelled = true }
        }

        fun of(id: String) = calls.last { it.call.id == id }

        var released = 0

        override fun release() {
            released++
        }
    }

    private class FailingSessions(private val inner: AgentSessions = MemoryAgentSessions()) : AgentSessions by inner {
        var fail = false
        override fun save(session: AgentSession) {
            if (fail) error("disk full")
            inner.save(session)
        }
    }

    private val owner = Queue()
    private val link = FakeLink()
    private val tools = FakeTools()
    private val sessions = FailingSessions()
    private val events = mutableListOf<TurnEvent>()
    private var locked = false
    private var contextFails = false
    private var next = 0
    private val context = TurnContext(InputSource.CHAT, "en-US", "UTC", "2026-12-01T13:42:00Z", null, "state", "index", "")
    private val loop = AgentTurnLoop(
        sessions = sessions,
        link = link,
        tools = tools,
        context = { request -> if (contextFails) error("no state") else context.copy(inputSource = request.id.source) },
        lockScreen = { locked },
        messages = ServiceMessages { it.name },
        owner = owner,
        deliver = { it.run() },
        listener = { events += it },
        ids = { (++next).toString() },
        functions = { offered },
        faults = { faults += it },
        permissionRequest = { localRequests.add(it); "Review requested." },
    )
    private val localRequests = mutableListOf<PermissionRequest>()

    @Test
    fun `direct permission commands stay local and the answer enters the session`() {
        send(request(1, "Grant microphone access to WhatsApp"))
        assertEquals(listOf(PermissionRequest("WhatsApp", "android.permission.RECORD_AUDIO", true)), localRequests)
        assertTrue(link.bodies.isEmpty())
        assertEquals("Review requested.", (sessions.current()!!.messages.last() as AgentMessage.Assistant).content)
        assertEquals(listOf("CHAT:r1", "CHAT:r1", "CHAT:r1"), events.map { it.requestId })
        send(request(2, "Revoke camera from Signal", InputSource.VOICE))
        assertEquals(PermissionRequest("Signal", "android.permission.CAMERA", false), localRequests.last())
        assertTrue(link.bodies.isEmpty())
    }

    @Test
    fun `locked devices never open a permission screen`() {
        locked = true
        send(request(1, "Allow Maps to use my location"))
        assertTrue(localRequests.isEmpty() && link.bodies.isEmpty())
        assertEquals(TurnEnd.Locked, (events.last() as TurnEvent.Ended).end)
    }

    private val faults = mutableListOf<TurnFault>()
    private var offered = emptyList<PublishedFunction>()

    private fun request(n: Int, text: String = "message $n", source: InputSource = InputSource.CHAT) =
        UserRequest(RequestId(source, "r$n"), text)

    private fun send(request: UserRequest) {
        loop.send(request)
        owner.drain()
    }

    private fun signal(stream: Int, signal: StreamSignal) {
        link.signals[stream](signal)
        owner.drain()
    }

    private fun chunk(stream: Int, delta: String, tail: String = "") = signal(
        stream,
        StreamSignal.Data("""{"id":"${link.requestId(stream)}","object":"chat.completion.chunk","choices":[{"index":0,"delta":$delta$tail}]}"""),
    )

    private fun text(stream: Int, text: String) = chunk(stream, JsonText.write(mapOf("content" to text)))

    private fun calls(stream: Int, vararg calls: ToolCall) =
        chunk(stream, JsonText.write(mapOf("tool_calls" to calls.mapIndexed { index, call -> AgentWire.toolCall(call) + ("index" to index) })))

    private fun finish(stream: Int, reason: FinishReason, state: String? = "state $stream", visual: String? = null) {
        val delta = JsonText.write(state?.let { mapOf("state" to it) } ?: emptyMap<String, Any?>())
        val alamos = visual?.let { ""","alamos":{"model":"claude-sonnet-5-5","execution":{"visual":"$it"}}""" }.orEmpty()
        signal(
            stream,
            StreamSignal.Data(
                """{"id":"${link.requestId(stream)}","object":"chat.completion.chunk","choices":[{"index":0,"delta":$delta,"finish_reason":"${reason.wire}"}],"usage":{"output_tokens":3}$alamos}""",
            ),
        )
    }

    private fun done(stream: Int) = signal(stream, StreamSignal.Data("[DONE]"))

    private fun reply(stream: Int, words: String) {
        text(stream, words)
        finish(stream, FinishReason.STOP)
        done(stream)
    }

    private fun toolRound(stream: Int, vararg calls: ToolCall, visual: String? = null) {
        calls(stream, *calls)
        finish(stream, FinishReason.TOOL_CALLS, visual = visual)
        done(stream)
    }

    private fun answer(id: String, content: String) {
        tools.of(id).progress(ToolProgress.Done(content))
        owner.drain()
    }

    private fun started(id: String) {
        tools.of(id).progress(ToolProgress.Started)
        owner.drain()
    }

    private fun ends() = events.filterIsInstance<TurnEvent.Ended>()

    private val read = ToolCall("call_1", "get_foreground_app", "{}")
    private val accounts = ToolCall("call_2", "list_accounts", "{}")
    private val start = ToolCall("call_t", "start_task", "{}")
    private val stop = ToolCall("call_s", "stop_task", "{}")
    private val ok = ToolResults.read(true, "x")
    private val confirmed = ToolResults.task(TaskResultStatus.CONFIRMED)

    @Test
    fun `a text reply streams its deltas in order, stores the state and ends at stop`() {
        send(request(1, source = InputSource.VOICE))
        val body = link.bodies.single()
        assertEquals(listOf("requestId", "sessionId", "stream", "messages", "context"), body.keys.toList())
        assertTrue((body["requestId"] as String).startsWith("TURN:"))
        assertTrue((body["sessionId"] as String).startsWith("ses_"))
        assertEquals(true, body["stream"])
        assertEquals(listOf<AgentMessage>(AgentMessage.User("message 1")), link.messages(0))
        assertEquals(context.copy(inputSource = InputSource.VOICE).toWire(), body["context"])

        text(0, "Let me ")
        text(0, "check.")
        finish(0, FinishReason.STOP, state = "<opaque>")
        done(0)

        assertEquals(
            listOf(
                TurnEvent.Received("VOICE:r1"),
                TurnEvent.Text("VOICE:r1", "Let me "),
                TurnEvent.Text("VOICE:r1", "check."),
                TurnEvent.Round("VOICE:r1", null, mapOf("output_tokens" to 3L)),
                TurnEvent.Ended("VOICE:r1", TurnEnd.Replied("Let me check.")),
            ),
            events,
        )
        assertEquals(
            listOf(AgentMessage.User("message 1"), AgentMessage.Assistant("Let me check.", emptyList(), "<opaque>")),
            sessions.current()!!.messages,
        )
        assertEquals(listOf(0), link.cancelled)
    }

    @Test
    fun `each post carries the Alamos functions that the phone holds when it posts`() {
        val note = PublishedFunction(
            FunctionName("app.alamos.fixture.note", "getNote"), "app.alamos.fixture.note", "Function Note",
            "Reads the note of the Function Note app.", emptyList(), StepClass.READ, 1,
        )
        send(request(1))
        offered = listOf(note)
        toolRound(0, read)
        answer("call_1", ok)

        assertEquals(null, link.bodies[0]["functions"])
        assertEquals(listOf("getNote"), (link.bodies[1]["functions"] as List<*>).map { (it as Map<*, *>)["id"] })
    }

    @Test
    fun `a tool round runs the tools and posts the results in call order, then the reply`() {
        send(request(1))
        toolRound(0, read, accounts, visual = "device")
        assertEquals(listOf("get_foreground_app", "list_accounts"), events.filterIsInstance<TurnEvent.Tools>().single().names)
        assertEquals(listOf("call_1", "call_2"), tools.calls.map { it.call.id })
        assertEquals("device", tools.calls.first().turn.visual)
        assertEquals(request(1), tools.calls.first().turn.request)
        assertEquals(1, link.bodies.size)

        answer("call_2", ToolResults.read(false, "denied"))
        assertEquals(1, link.bodies.size)
        answer("call_1", ok)

        assertEquals(
            listOf(
                AgentMessage.User("message 1"),
                AgentMessage.Assistant(null, listOf(read, accounts), "state 0"),
                AgentMessage.Tool("call_1", ok),
                AgentMessage.Tool("call_2", ToolResults.read(false, "denied")),
            ),
            link.messages(1),
        )
        assertNotEquals(link.requestId(0), link.requestId(1))
        assertEquals(link.bodies[0]["sessionId"], link.bodies[1]["sessionId"])
        reply(1, "Settings is in front.")
        assertEquals(TurnEvent.Ended("CHAT:r1", TurnEnd.Replied("Settings is in front.")), events.last())
    }

    @Test
    fun `the last round with tool calls answers them with the limit and posts no more`() {
        send(request(1))
        for (round in 0 until TurnLimits.MAX_ROUNDS) {
            val call = ToolCall("call_$round", "get_foreground_app", "{}")
            toolRound(round, call)
            if (round < TurnLimits.MAX_ROUNDS - 1) answer(call.id, ok)
        }
        assertEquals(TurnLimits.MAX_ROUNDS, link.bodies.size)
        assertEquals(TurnLimits.MAX_ROUNDS - 1, tools.calls.size)
        assertEquals(TurnEvent.Ended("CHAT:r1", TurnEnd.Failed("ROUND_LIMIT")), events.last())
        val last = sessions.current()!!.messages.last()
        assertEquals(AgentMessage.Tool("call_${TurnLimits.MAX_ROUNDS - 1}", ToolResults.read(false, ToolText.ROUND_LIMIT)), last)
    }

    @Test
    fun `the phone allows sixteen rounds, the same cap as the service, so the service gives its round without tools first`() {
        assertEquals(16, TurnLimits.MAX_ROUNDS)
    }

    @Test
    fun `the round count starts again for a run report, as the service counts it`() {
        send(request(1, "Turn on Wi-Fi"))
        toolRound(0, start)
        started("call_t")
        send(request(2, "What is data saver?"))
        reply(1, "Data saver limits data.")
        answer("call_t", confirmed)
        for (round in 2 until TurnLimits.MAX_ROUNDS + 1) {
            toolRound(round, ToolCall("call_$round", "get_foreground_app", "{}"))
            answer("call_$round", ok)
        }
        assertEquals(TurnLimits.MAX_ROUNDS + 2, link.bodies.size)
        assertTrue(ends().none { it.end is TurnEnd.Failed })
    }

    @Test
    fun `the round count starts again for each user message`() {
        send(request(1))
        for (round in 0 until TurnLimits.MAX_ROUNDS - 1) {
            toolRound(round, ToolCall("call_$round", "get_foreground_app", "{}"))
            answer("call_$round", ok)
        }
        reply(TurnLimits.MAX_ROUNDS - 1, "Done.")
        send(request(2))
        toolRound(TurnLimits.MAX_ROUNDS, ToolCall("call_x", "get_foreground_app", "{}"))
        answer("call_x", ok)
        assertEquals(TurnLimits.MAX_ROUNDS + 2, link.bodies.size)
    }

    @Test
    fun `an error event after the stream started ends the turn with the mapped message and keeps no partial text`() {
        send(request(1))
        text(0, "Let me")
        signal(0, StreamSignal.Data("""{"error":{"code":"timeout","message":"The provider did not answer."}}"""))
        signal(0, StreamSignal.Data("[DONE]"))
        assertEquals(TurnEvent.Ended("CHAT:r1", TurnEnd.Failed("TIMEOUT")), ends().single())
        assertEquals(listOf<AgentMessage>(AgentMessage.User("message 1")), sessions.current()!!.messages)
        assertEquals(listOf(0), link.cancelled)
    }

    @Test
    fun `a failure before the stream ends the turn with its cause`() {
        send(request(1))
        signal(0, StreamSignal.Failed("UNREACHABLE"))
        assertEquals(TurnEvent.Ended("CHAT:r1", TurnEnd.Failed("UNREACHABLE")), ends().single())
    }

    @Test
    fun `a stream that closes before the end mark, a bad chunk or another request ID ends the turn as a bad answer`() {
        val cases = listOf<(Int) -> Unit>(
            { stream -> signal(stream, StreamSignal.Closed) },
            { stream -> signal(stream, StreamSignal.Data("not json")) },
            { stream -> signal(stream, StreamSignal.Data("""{"id":"TURN:other","object":"chat.completion.chunk","choices":[]}""")) },
            { stream -> finish(stream, FinishReason.TOOL_CALLS); done(stream) },
            { stream -> calls(stream, read); finish(stream, FinishReason.STOP); done(stream) },
            { stream -> calls(stream, read); calls(stream, read) },
            { stream -> text(stream, "x"); done(stream) },
        )
        cases.forEachIndexed { index, case ->
            send(request(index))
            case(link.bodies.lastIndex)
            val expected = if (index == 0) "STREAM_CUT" else "BAD_RESPONSE"
            assertEquals(TurnEnd.Failed(expected), ends().last().end, "case $index")
        }
        assertEquals(cases.size, ends().size)
        assertEquals(
            listOf(
                TurnFault.CLOSE_WITHOUT_DONE,
                TurnFault.UNREADABLE_EVENT,
                TurnFault.FOREIGN_EVENT,
                TurnFault.FINISH_AGAINST_CALLS,
                TurnFault.FINISH_AGAINST_CALLS,
                TurnFault.REPEATED_CALL,
                TurnFault.ROUND_WITHOUT_FINISH,
            ),
            faults,
        )
    }

    @Test
    fun `an event after the finish reason is named as its own fault and a good turn names none`() {
        send(request(1))
        text(0, "Done")
        finish(0, FinishReason.STOP)
        done(0)
        assertEquals(emptyList(), faults)
        send(request(2))
        finish(1, FinishReason.STOP)
        text(1, "late")
        assertEquals(TurnEnd.Failed("BAD_RESPONSE"), ends().last().end)
        assertEquals(listOf(TurnFault.EVENT_AFTER_FINISH), faults)
    }

    @Test
    fun `a cut answer ends as truncated and keeps the text`() {
        send(request(1))
        text(0, "Part")
        finish(0, FinishReason.LENGTH)
        done(0)
        assertEquals(TurnEnd.Failed("TRUNCATED"), ends().single().end)
        assertEquals(AgentMessage.Assistant("Part", emptyList(), "state 0"), sessions.current()!!.messages.last())
    }

    @Test
    fun `an empty reply stores an empty text that reads back`() {
        send(request(1))
        finish(0, FinishReason.STOP, state = null)
        done(0)
        assertEquals(TurnEnd.Replied(""), ends().single().end)
        val stored = sessions.current()!!
        assertEquals(stored, AgentSessionFacts.read(stored.id, AgentSessionFacts.write(stored)))
    }

    @Test
    fun `cancel while streaming closes the stream, ends stopped and ignores later chunks`() {
        send(request(1))
        text(0, "Let")
        loop.cancel()
        owner.drain()
        text(0, " me")
        done(0)
        assertEquals(listOf(0), link.cancelled)
        assertEquals(listOf(TurnEvent.Received("CHAT:r1"), TurnEvent.Text("CHAT:r1", "Let"), TurnEvent.Ended("CHAT:r1", TurnEnd.Stopped)), events)
        assertEquals(listOf<AgentMessage>(AgentMessage.User("message 1")), sessions.current()!!.messages)
        send(request(2))
        assertEquals(listOf<AgentMessage>(AgentMessage.User("message 1"), AgentMessage.User("message 2")), link.messages(1))
    }

    @Test
    fun `cancel while reads run answers each open call as stopped, keeps the session valid and posts nothing`() {
        send(request(1))
        toolRound(0, read, accounts)
        answer("call_1", ok)
        loop.cancel()
        owner.drain()
        answer("call_2", ok)
        assertTrue(tools.of("call_2").cancelled)
        assertEquals(1, link.bodies.size)
        assertEquals(TurnEvent.Ended("CHAT:r1", TurnEnd.Stopped), ends().single())
        assertEquals(
            listOf(AgentMessage.Tool("call_1", ok), AgentMessage.Tool("call_2", ToolResults.stoppedByUser(accounts))),
            sessions.current()!!.messages.takeLast(2),
        )
    }

    @Test
    fun `cancel in each state twice and with nothing open changes nothing more`() {
        loop.cancel()
        owner.drain()
        assertEquals(emptyList(), events)
        send(request(1))
        reply(0, "Hi.")
        loop.cancel()
        loop.cancel()
        owner.drain()
        assertEquals(1, ends().size)
    }

    @Test
    fun `start task answers when the run ends and the phone posts again for the closing line`() {
        send(request(1))
        toolRound(0, start)
        started("call_t")
        assertEquals(1, link.bodies.size)
        answer("call_t", confirmed)
        assertEquals(AgentMessage.Tool("call_t", confirmed), link.messages(1).last())
        reply(1, "Wi-Fi is on.")
        assertEquals(TurnEnd.Replied("Wi-Fi is on."), ends().single().end)
    }

    @Test
    fun `cancel while a task runs stops the run, waits for its real end and posts nothing`() {
        send(request(1))
        toolRound(0, start, read)
        started("call_t")
        loop.cancel()
        owner.drain()
        assertTrue(tools.of("call_t").cancelled)
        assertEquals(emptyList(), ends())
        answer("call_t", ToolResults.task(TaskResultStatus.STOPPED))
        assertEquals(TurnEvent.Ended("CHAT:r1", TurnEnd.Stopped), ends().single())
        assertEquals(1, link.bodies.size)
        assertEquals(
            listOf(AgentMessage.Tool("call_t", ToolResults.task(TaskResultStatus.STOPPED)), AgentMessage.Tool("call_1", ToolResults.stoppedByUser(read))),
            sessions.current()!!.messages.takeLast(2),
        )
    }

    @Test
    fun `a user message while a task runs answers running, then the run end arrives as a run report`() {
        send(request(1, "Turn on Wi-Fi"))
        toolRound(0, start)
        started("call_t")
        send(request(2, "What is data saver?"))
        assertEquals(TurnEvent.Ended("CHAT:r1", TurnEnd.TaskRunning), ends().single())
        assertEquals(
            listOf(
                AgentMessage.User("Turn on Wi-Fi"),
                AgentMessage.Assistant(null, listOf(start), "state 0"),
                AgentMessage.Tool("call_t", ToolResults.task(TaskResultStatus.RUNNING)),
                AgentMessage.User("What is data saver?"),
            ),
            link.messages(1),
        )
        reply(1, "Data saver limits data.")
        answer("call_t", confirmed)
        assertEquals(
            listOf(AgentMessage.Assistant("Data saver limits data.", emptyList(), "state 1"), AgentMessage.RunReport(confirmed)),
            link.messages(2).takeLast(2),
        )
        reply(2, "Wi-Fi is on now.")
        assertEquals(TurnEvent.Ended("CHAT:r2", TurnEnd.Replied("Wi-Fi is on now.")), ends().last())
    }

    @Test
    fun `a run that ends while the next turn streams is reported after that turn ends`() {
        send(request(1))
        toolRound(0, start)
        started("call_t")
        send(request(2))
        text(1, "Working")
        answer("call_t", confirmed)
        assertEquals(2, link.bodies.size)
        finish(1, FinishReason.STOP)
        done(1)
        assertEquals(3, link.bodies.size)
        assertEquals(AgentMessage.RunReport(confirmed), link.messages(2).last())
    }

    @Test
    fun `a run that ends after a failed turn is kept in the session and sent with the next message`() {
        send(request(1))
        toolRound(0, start)
        started("call_t")
        send(request(2))
        answer("call_t", confirmed)
        signal(1, StreamSignal.Failed("UNREACHABLE"))
        assertEquals(2, link.bodies.size)
        send(request(3))
        assertEquals(listOf(AgentMessage.RunReport(confirmed), AgentMessage.User("message 3")), link.messages(2).takeLast(2))
    }

    @Test
    fun `stop task by message goes to the tools and the stopped run is reported`() {
        send(request(1))
        toolRound(0, start)
        started("call_t")
        send(request(2, "Stop"))
        toolRound(1, stop)
        answer("call_s", ToolResults.stop(true))
        answer("call_t", ToolResults.task(TaskResultStatus.STOPPED))
        assertEquals(3, link.bodies.size)
        reply(2, "Stopping.")
        assertEquals(4, link.bodies.size)
        assertEquals(AgentMessage.RunReport(ToolResults.task(TaskResultStatus.STOPPED)), link.messages(3).last())
    }

    @Test
    fun `a message while a turn streams, while reads run or while a task is not started yet is refused as busy`() {
        send(request(1))
        send(request(2))
        assertEquals(TurnEvent.Ended("CHAT:r2", TurnEnd.Busy), ends().single())
        toolRound(0, read, start)
        send(request(3))
        started("call_t")
        send(request(4))
        assertEquals(TurnEvent.Ended("CHAT:r3", TurnEnd.Busy), ends()[1])
        assertEquals(TurnEvent.Ended("CHAT:r1", TurnEnd.TaskRunning), ends()[2])
        send(request(5))
        assertEquals(TurnEvent.Ended("CHAT:r5", TurnEnd.Busy), ends()[3])
        assertEquals(1, link.bodies.size)
        answer("call_1", ok)
        assertEquals(AgentMessage.User("message 4"), link.messages(1).last())
    }

    @Test
    fun `two start task calls in one answer are both rejected and no task starts`() {
        send(request(1))
        toolRound(0, start, start.copy(id = "call_u"))
        assertEquals(emptyList(), tools.calls)
        assertEquals(
            listOf(
                AgentMessage.Tool("call_t", ToolResults.task(TaskResultStatus.REJECTED, reason = ToolText.ONE_TASK)),
                AgentMessage.Tool("call_u", ToolResults.task(TaskResultStatus.REJECTED, reason = ToolText.ONE_TASK)),
            ),
            link.messages(1).takeLast(2),
        )
    }

    @Test
    fun `a locked phone ends the turn before a post`() {
        locked = true
        send(request(1))
        assertEquals(TurnEnd.Locked, ends().single().end)
        assertEquals(0, link.bodies.size)
    }

    @Test
    fun `a context that cannot be read ends the turn before a post`() {
        contextFails = true
        send(request(1))
        assertEquals(TurnEnd.Failed("CONTEXT_FAILED"), ends().single().end)
        assertEquals(0, link.bodies.size)
    }

    @Test
    fun `a user message that cannot be saved is not sent`() {
        sessions.fail = true
        send(request(1))
        assertEquals(TurnEnd.Unsaved, ends().single().end)
        assertEquals(0, link.bodies.size)
        sessions.fail = false
        send(request(2))
        assertEquals(listOf<AgentMessage>(AgentMessage.User("message 2")), link.messages(0))
    }

    @Test
    fun `a stored session with an unanswered call is repaired before the next post`() {
        sessions.save(AgentSession("ses_old", listOf(AgentMessage.User("Turn on Wi-Fi"), AgentMessage.Assistant(null, listOf(start), "s"))))
        send(request(1))
        assertEquals("ses_old", link.bodies.single()["sessionId"])
        assertEquals(
            listOf(AgentMessage.Tool("call_t", ToolResults.interrupted(start)), AgentMessage.User("message 1")),
            link.messages(0).takeLast(2),
        )
    }

    @Test
    fun `the posted session is trimmed to whole turns under the limit`() {
        val big = "x".repeat(SessionLimits.MAX_CHARS / 2)
        sessions.save(AgentSession("ses_old", listOf(
            AgentMessage.User(big), AgentMessage.Assistant("a", emptyList(), null),
            AgentMessage.User(big), AgentMessage.Assistant("b", emptyList(), null),
        )))
        send(request(1))
        assertEquals(
            listOf(AgentMessage.User(big), AgentMessage.Assistant("b", emptyList(), null), AgentMessage.User("message 1")),
            link.messages(0),
        )
    }

    @Test
    fun `a new session starts with a new ID and only the new message`() {
        send(request(1))
        reply(0, "Hi.")
        loop.newSession("task-new")
        send(request(2))
        assertNotEquals(link.bodies[0]["sessionId"], link.bodies[1]["sessionId"])
        assertEquals(listOf<AgentMessage>(AgentMessage.User("message 2")), link.messages(1))
    }

    @Test
    fun `a new session takes the ID of its task`() {
        loop.newSession("task-7")
        send(request(1))
        assertEquals("ses_task-7", link.bodies[0]["sessionId"])
    }

    @Test
    fun `an opened session continues with its stored messages`() {
        send(request(1))
        reply(0, "Hi.")
        val first = link.bodies[0]["sessionId"] as String
        loop.newSession("other")
        send(request(2))
        reply(1, "Yes.")

        loop.openSession(first)
        owner.drain()
        send(request(3))

        assertEquals(first, link.bodies[2]["sessionId"])
        assertEquals(AgentMessage.User("message 1"), link.messages(2).first())
        assertEquals(AgentMessage.User("message 3"), link.messages(2).last())
        assertEquals(3, link.messages(2).size)
    }

    @Test
    fun `a session that opens during a turn stops the turn first`() {
        send(request(1))
        reply(0, "Hi.")
        val first = link.bodies[0]["sessionId"] as String
        loop.newSession("other")
        send(request(2))

        loop.openSession(first)
        owner.drain()
        assertEquals(TurnEvent.Ended("CHAT:r2", TurnEnd.Stopped), ends().last())
        reply(1, "Yes.")
        send(request(3))

        assertEquals(first, link.bodies[2]["sessionId"])
        assertEquals(AgentMessage.User("message 1"), link.messages(2).first())
        assertEquals(AgentMessage.User("message 3"), link.messages(2).last())
    }

    @Test
    fun `a message for the next session waits until the tools of the old turn stop`() {
        send(request(1))
        reply(0, "Hi.")
        val first = link.bodies[0]["sessionId"] as String
        loop.newSession("other")
        send(request(2))
        toolRound(1, start)

        loop.openSession(first)
        send(request(3))
        send(request(4))
        assertEquals(2, link.bodies.size)
        assertEquals(TurnEvent.Ended("CHAT:r4", TurnEnd.Busy), ends().last())

        answer("call_t", ToolResults.task(TaskResultStatus.STOPPED))
        assertEquals(TurnEvent.Ended("CHAT:r2", TurnEnd.Stopped), ends().last())
        assertEquals(first, link.bodies[2]["sessionId"])
        assertEquals(AgentMessage.User("message 3"), link.messages(2).last())
    }

    @Test
    fun `cancel also stops the message that waits for the next session`() {
        send(request(1))
        toolRound(0, start)
        loop.newSession("other")
        send(request(2))

        loop.cancel()
        owner.drain()
        assertEquals(TurnEvent.Ended("CHAT:r2", TurnEnd.Stopped), ends().last())
        answer("call_t", ToolResults.task(TaskResultStatus.STOPPED))
        assertEquals(1, link.bodies.size)

        send(request(3))
        assertEquals("ses_other", link.bodies[1]["sessionId"])
        assertEquals(listOf<AgentMessage>(AgentMessage.User("message 3")), link.messages(1))
    }

    @Test
    fun `the last of the sessions that the user opens during a turn is the one that opens`() {
        send(request(1))
        reply(0, "Hi.")
        val first = link.bodies[0]["sessionId"] as String
        loop.newSession("other")
        send(request(2))
        toolRound(1, start)

        loop.openSession(first)
        loop.newSession("newest")
        owner.drain()
        answer("call_t", ToolResults.task(TaskResultStatus.STOPPED))
        send(request(3))

        assertEquals("ses_newest", link.bodies[2]["sessionId"])
    }

    @Test
    fun `a new session during a turn stops the turn first and drops the report of the old run`() {
        send(request(1))
        toolRound(0, start)
        started("call_t")
        send(request(2))
        loop.newSession("task-new")
        owner.drain()
        assertEquals(TurnEvent.Ended("CHAT:r2", TurnEnd.Stopped), ends().last())
        answer("call_t", confirmed)
        assertEquals(2, link.bodies.size)
        send(request(3))
        assertNotEquals(link.bodies[0]["sessionId"], link.bodies[2]["sessionId"])
        assertEquals(listOf<AgentMessage>(AgentMessage.User("message 3")), link.messages(2))
    }

    @Test
    fun `cancel after a task answered running keeps the waiting message and posts nothing`() {
        send(request(1))
        toolRound(0, start, read)
        started("call_t")
        send(request(2))
        loop.cancel()
        owner.drain()
        assertEquals(TurnEvent.Ended("CHAT:r2", TurnEnd.Stopped), ends().last())
        assertEquals(1, link.bodies.size)
        assertEquals(AgentMessage.User("message 2"), sessions.current()!!.messages.last())
        answer("call_t", confirmed)
        assertEquals(1, link.bodies.size)
        assertEquals(AgentMessage.RunReport(confirmed), sessions.current()!!.messages.last())
    }

    @Test
    fun `a tool that throws is answered as a failed call and the turn goes on`() {
        val throwing = AgentTurnLoop(
            sessions, link, { _, _, _ -> error("broken") }, { context }, { false }, ServiceMessages { it.name },
            owner, { it.run() }, { events += it }, { (++next).toString() },
        )
        throwing.send(request(1))
        owner.drain()
        toolRound(0, read)
        assertEquals(AgentMessage.Tool("call_1", ToolResults.read(false, ToolText.CALL_FAILED)), link.messages(1).last())
    }

    @Test
    fun `a signal from an old stream never reaches the next turn`() {
        send(request(1))
        signal(0, StreamSignal.Failed("UNREACHABLE"))
        send(request(2))
        text(0, "old")
        reply(1, "new")
        assertEquals(listOf<TurnEvent>(TurnEvent.Text("CHAT:r2", "new")), events.filterIsInstance<TurnEvent.Text>())
    }

    @Test
    fun `a tool result that arrives after the turn moved on changes nothing`() {
        send(request(1))
        toolRound(0, read)
        answer("call_1", ok)
        answer("call_1", ToolResults.read(false, "late"))
        reply(1, "Done.")
        assertEquals(1, sessions.current()!!.messages.count { it is AgentMessage.Tool })
        assertIs<TurnEnd.Replied>(ends().single().end)
    }

    @Test
    fun `the first chunk of the service reports the request as received, one time`() {
        send(request(1))
        assertEquals(emptyList(), events.filterIsInstance<TurnEvent.Received>())

        text(0, "Let me ")
        text(0, "check.")
        toolRound(0, read)
        answer("call_1", ok)
        reply(1, "Done.")

        assertEquals(listOf(TurnEvent.Received("CHAT:r1")), events.filterIsInstance<TurnEvent.Received>())
        assertIs<TurnEvent.Received>(events.first())
    }

    @Test
    fun `a request that the service does not answer is not reported as received`() {
        send(request(1))
        signal(0, StreamSignal.Failed("offline"))
        send(request(2))
        signal(1, StreamSignal.Data("not a chunk"))

        assertEquals(emptyList(), events.filterIsInstance<TurnEvent.Received>())
    }

    @Test
    fun `a search activity gives merged events, stays in the stored session and is not posted again`() {
        send(request(1))
        chunk(0, """{"activity":{"kind":"web_search","id":"srv_1","status":"started","query":"news today"}}""")
        chunk(0, """{"activity":{"kind":"web_search","id":"srv_1","status":"done","sources":[{"title":"Paper","url":"https://paper.example/a"}]}}""")
        reply(0, "Rain.")

        val search = SearchActivity("srv_1", SearchStatus.DONE, "news today", listOf(WebSource("Paper", "https://paper.example/a")))
        assertEquals(
            listOf(TurnEvent.Search("CHAT:r1", SearchActivity("srv_1", SearchStatus.STARTED, "news today")), TurnEvent.Search("CHAT:r1", search)),
            events.filterIsInstance<TurnEvent.Search>(),
        )
        val stored = sessions.current()!!
        assertEquals(AgentMessage.Assistant("Rain.", emptyList(), "state 0", listOf(search)), stored.messages.last())
        assertEquals(stored, AgentSessionFacts.read(stored.id, AgentSessionFacts.write(stored)))

        send(request(2))
        val posted = (link.bodies.last()["messages"] as List<*>).map { it as Map<*, *> }
        assertTrue(posted.none { it.containsKey("activities") })
    }

    @Test
    fun `each end of a turn releases the tools`() {
        send(request(1))
        reply(0, "Done.")
        assertEquals(1, tools.released)

        send(request(2))
        loop.cancel()
        owner.drain()
        assertEquals(2, tools.released)
    }
}
