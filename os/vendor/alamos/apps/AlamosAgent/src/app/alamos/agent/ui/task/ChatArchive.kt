package app.alamos.agent.ui.task

import app.alamos.agent.domain.agent.AgentSession
import app.alamos.agent.domain.agent.AgentSessions
import app.alamos.agent.domain.agent.ChatLinks
import app.alamos.agent.domain.agent.ChatSummary
import app.alamos.agent.domain.orchestrator.TaskLedger
import app.alamos.agent.domain.orchestrator.TaskRecord
import java.util.concurrent.Executor

internal class OpenedChat(val session: AgentSession?, val task: TaskRecord?)

internal interface ChatArchive {
    fun chats(done: (List<ChatSummary>) -> Unit)

    fun tasks(done: (List<TaskRecord>) -> Unit)

    fun open(chatId: String, done: (OpenedChat) -> Unit)

    object None : ChatArchive {
        override fun chats(done: (List<ChatSummary>) -> Unit) = done(emptyList())

        override fun tasks(done: (List<TaskRecord>) -> Unit) = done(emptyList())

        override fun open(chatId: String, done: (OpenedChat) -> Unit) = done(OpenedChat(null, null))
    }
}

internal class StoredChats(
    private val sessions: AgentSessions,
    private val ledger: TaskLedger,
    private val worker: Executor,
    private val main: Executor,
) : ChatArchive {
    override fun chats(done: (List<ChatSummary>) -> Unit) = read(emptyList(), done) { sessions.list() }

    override fun tasks(done: (List<TaskRecord>) -> Unit) = read(emptyList(), done) { ledger.list() }

    override fun open(chatId: String, done: (OpenedChat) -> Unit) = read(OpenedChat(null, null), done) {
        val named = sessions.find(chatId)
        val task = ledger.find(ChatLinks.taskOf(chatId)) ?: named?.let(::taskOf)
        OpenedChat(named ?: task?.let(::sessionOf), task)
    }

    private fun taskOf(session: AgentSession): TaskRecord? {
        val title = ChatSummary.of(session, 0)?.title ?: return null
        return ledger.list().firstOrNull { record -> record.turns.firstOrNull()?.let { ChatLinks.titleOf(it.text) } == title }
    }

    private fun sessionOf(task: TaskRecord): AgentSession? {
        val title = task.turns.firstOrNull()?.let { ChatLinks.titleOf(it.text) } ?: return null
        return sessions.list().firstOrNull { it.title == title }?.let { sessions.find(it.id) }
    }

    private fun <T> read(empty: T, done: (T) -> Unit, load: () -> T) = worker.execute {
        val value = try {
            load()
        } catch (_: RuntimeException) {
            empty
        }
        main.execute { done(value) }
    }
}
