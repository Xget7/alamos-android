package app.alamos.agent.domain.agent

import app.alamos.agent.domain.command.StepClass
import app.alamos.agent.domain.function.FunctionName
import app.alamos.agent.domain.function.FunctionParameter
import app.alamos.agent.domain.function.PublishedFunction
import app.alamos.agent.domain.json.JsonText
import app.alamos.agent.domain.orchestrator.InputSource
import app.alamos.agent.domain.snapshot.input.PlannerSnapshot
import app.alamos.agent.domain.snapshot.state.Region
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

class AgentWireTest {
    private val call = ToolCall("call_1", "read_notification_text", "{}")
    private val messages = listOf(
        AgentMessage.User("What did Peter send me?"),
        AgentMessage.Assistant("Let me check.", listOf(call), "<opaque>"),
        AgentMessage.Tool("call_1", "{\"ok\":true,\"text\":\"...\"}"),
        AgentMessage.RunReport("{\"status\":\"confirmed\"}"),
        AgentMessage.Assistant("Done.", emptyList(), null),
    )

    @Test
    fun `each message has the Chat Completions form of section 13`() {
        assertEquals(
            listOf(
                mapOf("role" to "user", "content" to "What did Peter send me?"),
                mapOf(
                    "role" to "assistant", "content" to "Let me check.",
                    "tool_calls" to listOf(mapOf(
                        "id" to "call_1", "type" to "function",
                        "function" to mapOf("name" to "read_notification_text", "arguments" to "{}"),
                    )),
                    "state" to "<opaque>",
                ),
                mapOf("role" to "tool", "tool_call_id" to "call_1", "content" to "{\"ok\":true,\"text\":\"...\"}"),
                mapOf("role" to "system", "name" to "run_report", "content" to "{\"status\":\"confirmed\"}"),
                mapOf("role" to "assistant", "content" to "Done."),
            ),
            messages.map(AgentWire::message),
        )
    }

    @Test
    fun `an assistant message with only tool calls sends a null content`() {
        val wire = AgentWire.message(AgentMessage.Assistant(null, listOf(call), null))
        assertEquals(true, wire.containsKey("content"))
        assertNull(wire["content"])
    }

    @Test
    fun `each message reads back from its JSON text unchanged, the state included`() {
        for (message in messages) {
            val text = JsonText.write(AgentWire.message(message))
            assertEquals(message, AgentWire.readMessage(JsonText.read(text)))
        }
    }

    @Test
    fun `a message with an unknown role, a missing field or a wrong type does not read`() {
        val bad = listOf(
            mapOf("role" to "developer", "content" to "x"),
            mapOf("role" to "user"),
            mapOf("role" to "user", "content" to 3L),
            mapOf("role" to "tool", "content" to "x"),
            mapOf("role" to "system", "content" to "x"),
            mapOf("role" to "system", "name" to "other", "content" to "x"),
            mapOf("role" to "assistant", "content" to null),
            mapOf("role" to "assistant", "content" to "x", "state" to 1L),
            mapOf("role" to "assistant", "content" to null, "tool_calls" to listOf(mapOf("id" to "a", "type" to "function"))),
            mapOf("role" to "assistant", "content" to null, "tool_calls" to listOf(mapOf(
                "id" to "a", "type" to "other", "function" to mapOf("name" to "n", "arguments" to "{}"),
            ))),
            "user",
            null,
        )
        for (raw in bad) assertNull(AgentWire.readMessage(raw), raw.toString())
    }

    @Test
    fun `the request body holds the request ID, the session ID, stream, the messages and the context`() {
        val context = TurnContext(
            inputSource = InputSource.CHAT, locale = "en-US", timeZone = "America/Argentina/Buenos_Aires",
            localTime = "2026-12-01T10:42:00-03:00", foregroundApp = null,
            deviceState = "state", notifications = "index", screen = "",
        )
        val body = TurnRequest("TURN:1", "ses_1", messages.take(3), context).toWire()
        assertEquals(listOf("requestId", "sessionId", "stream", "messages", "context"), body.keys.toList())
        assertEquals("TURN:1", body["requestId"])
        assertEquals("ses_1", body["sessionId"])
        assertEquals(true, body["stream"])
        assertEquals(messages.take(3).map(AgentWire::message), body["messages"])
        assertEquals(
            mapOf(
                "inputSource" to "chat", "locale" to "en-US", "timeZone" to "America/Argentina/Buenos_Aires",
                "localTime" to "2026-12-01T10:42:00-03:00", "foregroundApp" to null,
                "deviceState" to "state", "notifications" to "index", "screen" to "",
            ),
            body["context"],
        )
    }

    @Test
    fun `the request body carries the Alamos functions after the context, with for only when the target differs`() {
        val context = TurnContext(
            inputSource = InputSource.CHAT, locale = "en-US", timeZone = "UTC",
            localTime = "2026-12-01T10:42:00-03:00", foregroundApp = null,
            deviceState = "state", notifications = "index", screen = "",
        )
        val functions = listOf(
            PublishedFunction(
                FunctionName("app.alamos.fixture.note", "saveNote"), "app.alamos.fixture.note", "Function Note",
                "Replaces the note of the Function Note app with the given text.",
                listOf(FunctionParameter("text", true, "The new text of the note. Format: text of 1 to 2000 characters.")),
                StepClass.REVERSIBLE, 1,
            ),
            PublishedFunction(
                FunctionName("app.alamos.adapter", "findContact"), "com.google.android.contacts", "Contacts",
                "Finds a contact in the Contacts app.", emptyList(), StepClass.READ, 1,
            ),
            PublishedFunction(
                FunctionName("com.android.dialer", "placeCall"), "com.android.dialer", "Phone",
                "Starts a phone call.", emptyList(), StepClass.IRREVERSIBLE, 1, shows = true,
            ),
        )

        val body = TurnRequest("TURN:1", "ses_1", messages.take(1), context, functions).toWire()

        assertEquals(listOf("requestId", "sessionId", "stream", "messages", "context", "functions"), body.keys.toList())
        assertEquals(
            listOf(
                mapOf(
                    "app" to "app.alamos.fixture.note", "label" to "Function Note", "id" to "saveNote", "class" to "reversible",
                    "does" to "Replaces the note of the Function Note app with the given text.",
                    "params" to listOf(mapOf("name" to "text", "required" to true, "does" to "The new text of the note. Format: text of 1 to 2000 characters.")),
                ),
                mapOf(
                    "app" to "app.alamos.adapter", "for" to "com.google.android.contacts", "label" to "Contacts", "id" to "findContact",
                    "class" to "read", "does" to "Finds a contact in the Contacts app.", "params" to emptyList<Any>(),
                ),
                mapOf(
                    "app" to "com.android.dialer", "label" to "Phone", "id" to "placeCall", "class" to "irreversible", "shows" to true,
                    "does" to "Starts a phone call.", "params" to emptyList<Any>(),
                ),
            ),
            JsonText.read(JsonText.write(body["functions"])),
        )
        assertEquals(listOf("app", "label", "id", "class", "does", "params"), (JsonText.read(JsonText.write(body["functions"])) as List<*>).filterIsInstance<Map<*, *>>().first().keys.toList())
    }

    @Test
    fun `the context takes the local time from the snapshot and drops a foreground app that is not a package name`() {
        val snapshot = PlannerSnapshot(Region("es-AR", "America/Argentina/Buenos_Aires"), "state", "index", "2026-12-01T10:42:00-03:00")
        val voice = TurnContext.from(InputSource.VOICE, snapshot, "com.android.settings")
        assertEquals("voice", voice.toWire()["inputSource"])
        assertEquals("2026-12-01T10:42:00-03:00", voice.toWire()["localTime"])
        assertEquals("com.android.settings", voice.toWire()["foregroundApp"])
        assertEquals("es-AR", voice.toWire()["locale"])
        assertNull(TurnContext.from(InputSource.CHAT, snapshot, "not a package").toWire()["foregroundApp"])
    }

    @Test
    fun `the context names Allow All only when the setting is on`() {
        val snapshot = PlannerSnapshot(Region("en-US", "UTC"), "state", "index", "2026-12-01T13:42:00Z")

        assertFalse("allowAll" in TurnContext.from(InputSource.CHAT, snapshot, null).toWire())
        assertEquals(true, TurnContext.from(InputSource.CHAT, snapshot, null, allowAll = true).toWire()["allowAll"])
    }
}
