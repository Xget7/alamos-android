package app.alamos.agent.ui.task

import app.alamos.agent.domain.agent.AgentMessage
import app.alamos.agent.domain.agent.AgentSession
import app.alamos.agent.domain.agent.AgentSessions
import app.alamos.agent.domain.agent.ChatSummary
import app.alamos.agent.domain.agent.MemoryAgentSessions
import app.alamos.agent.domain.orchestrator.InputSource
import app.alamos.agent.domain.orchestrator.MemoryTaskLedger
import app.alamos.agent.domain.orchestrator.TaskRecord
import app.alamos.agent.domain.orchestrator.TurnRecord
import java.util.concurrent.Executor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ChatArchiveTest {
    private var now = 0L
    private val sessions = MemoryAgentSessions { now }
    private val ledger = MemoryTaskLedger("session-test")
    private val direct = Executor { it.run() }
    private val archive = StoredChats(sessions, ledger, direct, direct)

    private fun session(id: String, vararg texts: String) =
        AgentSession(id, texts.map { AgentMessage.User(it) }).also {
            now += 1_000
            sessions.save(it)
        }

    private fun task(id: String, text: String) =
        TaskRecord(id, InputSource.CHAT, 1L, listOf(TurnRecord("CHAT:$id", text, InputSource.CHAT, 1L))).also(ledger::save)

    private fun opened(id: String): OpenedChat {
        var result: OpenedChat? = null
        archive.open(id) { result = it }
        return checkNotNull(result)
    }

    @Test
    fun `chats come newest first with the first line of the first request as the title`() {
        session("ses_a", "Open Wi-Fi\nand Bluetooth", "Thanks")
        session("ses_b", "  What is the weather?  ")
        session("ses_empty")
        var listed = emptyList<ChatSummary>()
        archive.chats { listed = it }
        assertEquals(listOf(ChatSummary("ses_b", "What is the weather?", 2_000), ChatSummary("ses_a", "Open Wi-Fi", 1_000)), listed)
    }

    @Test
    fun `a chat opens with the task that has its ID`() {
        val saved = session("ses_t1", "Open Wi-Fi")
        val record = task("t1", "Open Wi-Fi")
        task("t2", "Open Wi-Fi")
        val chat = opened("ses_t1")
        assertEquals(saved, chat.session)
        assertEquals(record, chat.task)
    }

    @Test
    fun `a chat from before the ID link opens with the task that has the same first request`() {
        val saved = session("ses_old", "Open the browser")
        val record = task("t9", "Open the browser")
        assertEquals(record, opened("ses_old").task)
        assertEquals(saved, opened("ses_t9").session)
    }

    @Test
    fun `a chat with no task and a task with no chat open with the part that exists`() {
        val saved = session("ses_only", "Hello")
        val record = task("alone", "Open Settings")
        assertEquals(saved, opened("ses_only").session)
        assertNull(opened("ses_only").task)
        assertNull(opened("ses_alone").session)
        assertEquals(record, opened("ses_alone").task)
    }

    @Test
    fun `a store that fails gives an empty answer`() {
        val broken = object : AgentSessions by sessions {
            override fun list(): List<ChatSummary> = error("closed")

            override fun find(id: String): AgentSession? = error("closed")
        }
        val failing = StoredChats(broken, ledger, direct, direct)
        var listed: List<ChatSummary>? = null
        failing.chats { listed = it }
        assertEquals(emptyList(), listed)
        var chat: OpenedChat? = null
        failing.open("ses_x") { chat = it }
        assertNull(chat?.session)
        assertNull(chat?.task)
    }
}
