package app.alamos.agent.domain.agent

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

class TurnChunkTest {
    private fun chunk(delta: String, tail: String = "") =
        """{"id":"TURN:1","object":"chat.completion.chunk","choices":[{"index":0,"delta":$delta$tail}]}"""

    @Test
    fun `the end mark reads as done`() {
        assertEquals(StreamEvent.Done, TurnChunk.read("[DONE]"))
    }

    @Test
    fun `a text delta reads with its request ID`() {
        val event = assertIs<StreamEvent.Chunk>(TurnChunk.read(chunk("""{"role":"assistant","content":"Let me "}""")))
        assertEquals("TURN:1", event.id)
        assertEquals("Let me ", event.text)
        assertEquals(emptyList(), event.toolCalls)
        assertNull(event.finish)
    }

    @Test
    fun `a complete tool call reads in one chunk`() {
        val event = assertIs<StreamEvent.Chunk>(TurnChunk.read(chunk(
            """{"tool_calls":[{"index":0,"id":"call_1","type":"function","function":{"name":"read_notification_text","arguments":"{}"}}]}""",
        )))
        assertEquals(listOf(ToolCall("call_1", "read_notification_text", "{}")), event.toolCalls)
    }

    @Test
    fun `the last chunk carries the state, the finish reason, the usage and the alamos object`() {
        val text = """{"id":"TURN:1","object":"chat.completion.chunk","choices":[{"index":0,"delta":{"state":"<opaque>"},"finish_reason":"tool_calls"}],""" +
            """"usage":{"input_tokens":10},"alamos":{"model":"claude-sonnet-5-5","execution":{"visual":"device"}}}"""
        val event = assertIs<StreamEvent.Chunk>(TurnChunk.read(text))
        assertEquals("<opaque>", event.state)
        assertEquals(FinishReason.TOOL_CALLS, event.finish)
        assertEquals(mapOf("input_tokens" to 10L), event.usage)
        assertEquals("claude-sonnet-5-5", event.model)
        assertEquals("device", event.visual)
    }

    @Test
    fun `each finish reason of the contract reads`() {
        for (reason in FinishReason.entries) {
            val event = assertIs<StreamEvent.Chunk>(TurnChunk.read(chunk("{}", ""","finish_reason":"${reason.wire}"""")))
            assertEquals(reason, event.finish)
        }
    }

    @Test
    fun `an error event reads with its code and message`() {
        assertEquals(
            StreamEvent.Failure("timeout", "The provider did not answer."),
            TurnChunk.read("""{"error":{"code":"timeout","message":"The provider did not answer."}}"""),
        )
        assertEquals(StreamEvent.Failure(null, null), TurnChunk.read("""{"error":{}}"""))
    }

    @Test
    fun `a chunk with no choices reads as an empty chunk`() {
        val event = assertIs<StreamEvent.Chunk>(TurnChunk.read("""{"id":"TURN:1","object":"chat.completion.chunk","choices":[]}"""))
        assertNull(event.text)
        assertNull(event.finish)
    }

    @Test
    fun `a chunk that breaks the contract does not read`() {
        val bad = listOf(
            "",
            "not json",
            "[]",
            """{"object":"chat.completion","choices":[]}""",
            """{"object":"chat.completion.chunk"}""",
            chunk("""{"role":"user","content":"x"}"""),
            chunk("""{"content":3}"""),
            chunk("""{"state":3}"""),
            chunk("{}", ""","finish_reason":"content_filter""""),
            chunk("""{"tool_calls":[{"index":0,"id":"call_1","type":"function","function":{"name":"x"}}]}"""),
            chunk("""{"tool_calls":[{"index":0,"type":"function","function":{"name":"x","arguments":"{}"}}]}"""),
            chunk("""{"tool_calls":[{"index":0,"id":"","type":"function","function":{"name":"x","arguments":"{}"}}]}"""),
            """{"error":"x"}""",
        )
        for (text in bad) assertNull(TurnChunk.read(text), text)
    }

    @Test
    fun `a web search activity reads with its query and only its public sources`() {
        val started = assertIs<StreamEvent.Chunk>(TurnChunk.read(chunk("""{"activity":{"kind":"web_search","id":"srv_1","status":"started","query":"news today"}}""")))
        assertEquals(SearchActivity("srv_1", SearchStatus.STARTED, "news today"), started.search)

        val done = assertIs<StreamEvent.Chunk>(TurnChunk.read(chunk(
            """{"activity":{"kind":"web_search","id":"srv_1","status":"done","sources":[{"title":"Paper","url":"https://paper.example/a"},{"title":"Local","url":"http://192.168.0.2/"},{"title":"Bad","url":"javascript:alert(1)"}]}}""",
        )))
        assertEquals(SearchActivity("srv_1", SearchStatus.DONE, "", listOf(WebSource("Paper", "https://paper.example/a"))), done.search)
    }

    @Test
    fun `an activity of another kind or with an unknown status does not read`() {
        assertNull(assertIs<StreamEvent.Chunk>(TurnChunk.read(chunk("""{"activity":{"kind":"code","id":"x","status":"started"}}"""))).search)
        assertNull(assertIs<StreamEvent.Chunk>(TurnChunk.read(chunk("""{"activity":{"kind":"web_search","id":"x","status":"later"}}"""))).search)
    }
}
