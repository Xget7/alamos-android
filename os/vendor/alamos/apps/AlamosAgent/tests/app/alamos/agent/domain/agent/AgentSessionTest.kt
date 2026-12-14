package app.alamos.agent.domain.agent

import app.alamos.agent.domain.json.JsonText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AgentSessionTest {
    private fun turn(n: Int, tools: Int = 1): List<AgentMessage> = buildList {
        add(AgentMessage.User("message $n"))
        val calls = (1..tools).map { ToolCall("call_${n}_$it", "get_foreground_app", "{}") }
        add(AgentMessage.Assistant("Let me check.", calls, "state $n"))
        calls.forEach { add(AgentMessage.Tool(it.id, "{\"ok\":true,\"text\":\"result $n\"}")) }
        add(AgentMessage.Assistant("Answer $n.", emptyList(), "final $n"))
    }

    private fun cost(messages: List<AgentMessage>) = messages.sumOf(AgentSession::cost)

    @Test
    fun `a session under the limit keeps every message`() {
        val session = AgentSession("ses_1", turn(1) + turn(2))
        assertEquals(session, session.trimmed(cost(session.messages)))
    }

    @Test
    fun `trim removes whole old turns from the start and keeps the order`() {
        val messages = turn(1) + turn(2) + turn(3)
        val limit = cost(turn(2) + turn(3))
        assertEquals(turn(2) + turn(3), AgentSession("ses_1", messages).trimmed(limit).messages)
        assertEquals(turn(3), AgentSession("ses_1", messages).trimmed(limit - 1).messages)
    }

    @Test
    fun `trim never separates a tool call from its result, for every limit`() {
        val messages = turn(1, tools = 3) + turn(2, tools = 2) + turn(3, tools = 1)
        for (limit in 0..cost(messages)) {
            val kept = AgentSession("ses_1", messages).trimmed(limit).messages
            assertTrue(kept.first() is AgentMessage.User, "limit $limit")
            assertEquals(messages.takeLast(kept.size), kept, "limit $limit")
            val answered = kept.filterIsInstance<AgentMessage.Tool>().map { it.toolCallId }.toSet()
            val called = kept.filterIsInstance<AgentMessage.Assistant>().flatMap { it.toolCalls }.map { it.id }.toSet()
            assertEquals(called, answered, "limit $limit")
        }
    }

    @Test
    fun `the newest turn stays even when it is larger than the limit`() {
        val messages = turn(1) + turn(2)
        assertEquals(turn(2), AgentSession("ses_1", messages).trimmed(0).messages)
    }

    @Test
    fun `a run report and a queued message stay with the turn that they follow`() {
        val first = listOf(
            AgentMessage.User("Turn on Wi-Fi"),
            AgentMessage.Assistant(null, listOf(ToolCall("call_1", "start_task", "{}")), null),
            AgentMessage.Tool("call_1", "{\"status\":\"running\"}"),
        )
        val second = listOf(
            AgentMessage.User("Is it done?"),
            AgentMessage.Assistant("Not yet.", emptyList(), null),
            AgentMessage.RunReport("{\"status\":\"confirmed\"}"),
            AgentMessage.Assistant("Wi-Fi is on.", emptyList(), null),
        )
        assertEquals(second, AgentSession("ses_1", first + second).trimmed(cost(second)).messages)
    }

    @Test
    fun `an empty session stays empty`() {
        assertEquals(emptyList(), AgentSession("ses_1", emptyList()).trimmed(0).messages)
    }

    @Test
    fun `repair answers each tool call that has no result, after the results it has`() {
        val messages = listOf(
            AgentMessage.User("Turn on Wi-Fi and read Peter"),
            AgentMessage.Assistant(null, listOf(
                ToolCall("call_1", "read_notification_text", "{}"),
                ToolCall("call_2", "start_task", "{}"),
                ToolCall("call_3", "get_foreground_app", "{}"),
            ), null),
            AgentMessage.Tool("call_1", "{\"ok\":true,\"text\":\"x\"}"),
        )
        val repaired = AgentSession("ses_1", messages).repaired().messages
        assertEquals(
            messages + listOf(
                AgentMessage.Tool("call_2", ToolResults.task(TaskResultStatus.FAILED, reason = ToolText.INTERRUPTED)),
                AgentMessage.Tool("call_3", ToolResults.read(false, ToolText.INTERRUPTED)),
            ),
            repaired,
        )
        assertEquals(repaired, AgentSession("ses_1", repaired).repaired().messages)
    }

    @Test
    fun `the stored form reads back the same session, the state strings included`() {
        val session = AgentSession("ses_1", turn(1) + listOf(AgentMessage.RunReport("{\"status\":\"stopped\"}")))
        assertEquals(session, AgentSessionFacts.read("ses_1", AgentSessionFacts.write(session)))
    }

    @Test
    fun `a stored form that is not JSON, has a bad message or is empty does not read`() {
        assertNull(AgentSessionFacts.read("ses_1", "not json"))
        assertNull(AgentSessionFacts.read("ses_1", "{}"))
        assertNull(AgentSessionFacts.read("ses_1", JsonText.write(mapOf("messages" to listOf(mapOf("role" to "x"))))))
        assertNull(AgentSessionFacts.read("", AgentSessionFacts.write(AgentSession("ses_1", turn(1)))))
        assertEquals(AgentSession("ses_1", emptyList()), AgentSessionFacts.read("ses_1", AgentSessionFacts.write(AgentSession("ses_1", emptyList()))))
    }

    @Test
    fun `the memory store keeps the current session until clear`() {
        val store = MemoryAgentSessions()
        assertNull(store.current())
        val session = AgentSession("ses_1", turn(1))
        store.save(session)
        assertEquals(session, store.current())
        store.clear()
        assertNull(store.current())
    }

    @Test
    fun `one oversized message is shortened and the rest of the session is kept`() {
        val huge = AgentMessage.User("x".repeat(SessionLimits.MAX_STORED_CHARS))
        val session = AgentSession("ses_1", turn(1) + huge + AgentMessage.Assistant("Done.", emptyList(), null))

        val read = assertNotNull(AgentSessionFacts.read("ses_1", AgentSessionFacts.write(session)))

        assertEquals(session.messages.size, read.messages.size)
        assertEquals(turn(1), read.messages.take(turn(1).size))
        assertEquals(session.messages.last(), read.messages.last())
        val shortened = read.messages[turn(1).size] as AgentMessage.User
        assertTrue(shortened.content.length < huge.content.length)
        assertTrue(shortened.content.startsWith("xxx"))
    }

    @Test
    fun `one oversized turn keeps the session readable with every message of the turn`() {
        val calls = (1..40).map { ToolCall("call_$it", "read_screen", "{}") }
        val bigTurn = buildList {
            add(AgentMessage.User("Read every screen."))
            calls.forEach {
                add(AgentMessage.Assistant(null, listOf(it), null))
                add(AgentMessage.Tool(it.id, "y".repeat(15_000)))
            }
            add(AgentMessage.Assistant("All read.", emptyList(), null))
        }
        val session = AgentSession("ses_1", turn(1) + bigTurn)

        val facts = AgentSessionFacts.write(session)
        val read = assertNotNull(AgentSessionFacts.read("ses_1", facts))

        assertTrue(facts.length <= SessionLimits.MAX_STORED_CHARS)
        assertEquals(bigTurn.map { it::class }, read.messages.takeLast(bigTurn.size).map { it::class })
        assertEquals(bigTurn.first(), read.messages.takeLast(bigTurn.size).first())
        assertEquals(bigTurn.last(), read.messages.last())
        assertEquals(calls.map { it.id }, read.messages.filterIsInstance<AgentMessage.Tool>().takeLast(calls.size).map { it.toolCallId })
    }
}
