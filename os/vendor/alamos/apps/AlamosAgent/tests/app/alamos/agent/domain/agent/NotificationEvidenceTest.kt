package app.alamos.agent.domain.agent

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class NotificationEvidenceTest {
    private val message = """n3 12:00 app=com.whatsapp title="Casey" text="42 Example Street" shown"""
    private val purposes = listOf("Open Uber", "[notification:n3] Enter 42 Example Street", "Show route")
    private val turn = listOf(
        AgentMessage.User("Go to the address Casey sent"),
        AgentMessage.Assistant(null, listOf(ToolCall("read1", "read_notification_text", "{}")), null),
        AgentMessage.Tool("read1", ToolResults.read(true, "n4 12:01 private shown\n$message")),
    )

    @Test fun onlyTheReferencedStepGetsTheMatchingLine() {
        assertEquals(mapOf(1 to message), NotificationEvidence.bind(purposes, turn))
        assertEquals(emptyMap(), NotificationEvidence.bind(listOf("Open Uber"), turn))
    }

    @Test fun missingStaleOrUnrelatedResultsCannotSupplyADestination() {
        assertNull(NotificationEvidence.bind(purposes, turn + AgentMessage.User("Use a different address")))
        assertNull(NotificationEvidence.bind(purposes, turn.takeLast(1)))
        assertNull(NotificationEvidence.bind(purposes, turn.dropLast(1) + AgentMessage.Tool("read1", ToolResults.read(false, message))))
        assertNull(NotificationEvidence.bind(listOf("[notification:n7] Enter destination"), turn))
    }
}
