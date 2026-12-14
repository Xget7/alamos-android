package app.alamos.agent.domain.agent

import app.alamos.agent.domain.json.JsonError
import app.alamos.agent.domain.json.JsonText
import app.alamos.agent.domain.json.StoredText

internal object SessionLimits {
    const val MAX_CHARS = 96_000
    const val MAX_STORED_CHARS = 4 * MAX_CHARS
    const val MAX_MESSAGE_CHARS = 16_000
    const val MIN_MESSAGE_CHARS = 256
}

internal data class AgentSession(val id: String, val messages: List<AgentMessage>) {
    fun with(message: AgentMessage) = copy(messages = messages + message)

    fun trimmed(limit: Int = SessionLimits.MAX_CHARS): AgentSession {
        val turns = turns()
        var total = turns.sumOf { turn -> turn.sumOf(::cost) }
        var first = 0
        while (total > limit && first < turns.size - 1) {
            total -= turns[first].sumOf(::cost)
            first++
        }
        return if (first == 0) this else copy(messages = turns.drop(first).flatten())
    }

    fun shortened(limit: Int): AgentSession = copy(messages = messages.map { shortened(it, limit) })

    fun repaired(): AgentSession {
        val result = mutableListOf<AgentMessage>()
        var index = 0
        while (index < messages.size) {
            val message = messages[index++]
            result += message
            if (message !is AgentMessage.Assistant || message.toolCalls.isEmpty()) continue
            val answered = mutableSetOf<String>()
            while (index < messages.size && messages[index] is AgentMessage.Tool) {
                val tool = messages[index++] as AgentMessage.Tool
                answered += tool.toolCallId
                result += tool
            }
            message.toolCalls.filter { it.id !in answered }
                .forEach { result += AgentMessage.Tool(it.id, ToolResults.interrupted(it)) }
        }
        return if (result.size == messages.size) this else copy(messages = result)
    }

    private fun turns(): List<List<AgentMessage>> {
        val turns = mutableListOf<MutableList<AgentMessage>>()
        for (message in messages) {
            if (message is AgentMessage.User || turns.isEmpty()) turns += mutableListOf<AgentMessage>()
            turns.last() += message
        }
        return turns
    }

    companion object {
        fun cost(message: AgentMessage): Int = JsonText.write(AgentWire.stored(message)).length

        private fun shortened(message: AgentMessage, limit: Int): AgentMessage = when (message) {
            is AgentMessage.User -> message.copy(content = StoredText.cut(message.content, limit))
            is AgentMessage.Assistant -> message.copy(content = message.content?.let { StoredText.cut(it, limit) })
            is AgentMessage.Tool -> message.copy(content = StoredText.cut(message.content, limit))
            is AgentMessage.RunReport -> message.copy(content = StoredText.cut(message.content, limit))
        }
    }
}

internal data class ChatSummary(val id: String, val title: String, val updatedAt: Long) {
    companion object {
        fun of(session: AgentSession, updatedAt: Long): ChatSummary? {
            val asked = session.messages.firstNotNullOfOrNull { (it as? AgentMessage.User)?.content?.trim()?.takeIf(String::isNotEmpty) }
            return asked?.let { ChatSummary(session.id, ChatLinks.titleOf(it), updatedAt) }
        }
    }
}

internal interface AgentSessions {
    fun current(): AgentSession?

    fun save(session: AgentSession)

    fun clear()

    fun list(): List<ChatSummary>

    fun find(id: String): AgentSession?

    fun select(id: String)
}

internal class MemoryAgentSessions(private val clock: () -> Long = System::currentTimeMillis) : AgentSessions {
    private val saved = LinkedHashMap<String, Pair<AgentSession, Long>>()
    private var selected: String? = null

    @Synchronized
    override fun current(): AgentSession? = selected?.let(saved::get)?.first

    @Synchronized
    override fun save(session: AgentSession) {
        saved[session.id] = session to clock()
        selected = session.id
    }

    @Synchronized
    override fun clear() {
        selected = null
    }

    @Synchronized
    override fun list(): List<ChatSummary> = saved.values.sortedByDescending { it.second }
        .mapNotNull { (session, at) -> ChatSummary.of(session, at) }

    @Synchronized
    override fun find(id: String): AgentSession? = saved[id]?.first

    @Synchronized
    override fun select(id: String) {
        selected = id
    }
}

internal object ChatLinks {
    private const val MAX_TITLE = 120

    fun titleOf(text: String): String = text.trim().lineSequence().first().take(MAX_TITLE)

    fun sessionOf(taskId: String): String = AgentValue.SESSION_PREFIX + taskId

    fun taskOf(sessionId: String): String = sessionId.removePrefix(AgentValue.SESSION_PREFIX)
}

internal object AgentSessionFacts {
    fun write(session: AgentSession): String {
        var limit = SessionLimits.MAX_MESSAGE_CHARS
        val shortened = session.shortened(limit)
        var stored = shortened.trimmed(SessionLimits.MAX_STORED_CHARS - encode(emptyList()).length - shortened.messages.size)
        var text = encode(stored.messages)
        while (text.length > SessionLimits.MAX_STORED_CHARS && limit > SessionLimits.MIN_MESSAGE_CHARS) {
            limit /= 2
            stored = stored.shortened(limit)
            text = encode(stored.messages)
        }
        return if (text.length <= SessionLimits.MAX_STORED_CHARS) text else encode(emptyList())
    }

    private fun encode(messages: List<AgentMessage>): String =
        JsonText.write(mapOf(AgentField.MESSAGES to messages.map(AgentWire::stored)))

    fun read(id: String, facts: String): AgentSession? {
        if (id.isEmpty() || facts.length > SessionLimits.MAX_STORED_CHARS) return null
        val root = try {
            JsonText.read(facts)
        } catch (_: JsonError) {
            return null
        } as? Map<*, *> ?: return null
        val raw = root[AgentField.MESSAGES] as? List<*> ?: return null
        return AgentSession(id, raw.map { AgentWire.readMessage(it) ?: return null })
    }
}
