package app.alamos.agent.domain.agent

import app.alamos.agent.domain.function.FunctionField
import app.alamos.agent.domain.function.FunctionWire
import app.alamos.agent.domain.function.PublishedFunction

internal object AgentField {
    const val REQUEST_ID = "requestId"
    const val SESSION_ID = "sessionId"
    const val STREAM = "stream"
    const val MESSAGES = "messages"
    const val CONTEXT = "context"
    const val LOCAL_TIME = "localTime"
    const val ALLOW_ALL = "allowAll"
    const val ROLE = "role"
    const val CONTENT = "content"
    const val NAME = "name"
    const val TOOL_CALLS = "tool_calls"
    const val TOOL_CALL_ID = "tool_call_id"
    const val STATE = "state"
    const val ID = "id"
    const val TYPE = "type"
    const val FUNCTION = "function"
    const val ARGUMENTS = "arguments"
    const val OBJECT = "object"
    const val CHOICES = "choices"
    const val INDEX = "index"
    const val DELTA = "delta"
    const val FINISH_REASON = "finish_reason"
    const val USAGE = "usage"
    const val ALAMOS = "alamos"
    const val MODEL = "model"
    const val EXECUTION = "execution"
    const val VISUAL = "visual"
    const val ERROR = "error"
    const val CODE = "code"
    const val MESSAGE = "message"
}

internal object AgentRole {
    const val USER = "user"
    const val ASSISTANT = "assistant"
    const val TOOL = "tool"
    const val SYSTEM = "system"
}

internal object AgentValue {
    const val FUNCTION = "function"
    const val RUN_REPORT = "run_report"
    const val CHUNK_OBJECT = "chat.completion.chunk"
    const val DONE = "[DONE]"
    const val REQUEST_PREFIX = "TURN:"
    const val SESSION_PREFIX = "ses_"
}

internal object AgentWire {
    fun stored(message: AgentMessage): Map<String, Any?> {
        val wire = message(message)
        if (message !is AgentMessage.Assistant || message.searches.isEmpty()) return wire
        return wire + (ActivityField.ACTIVITIES to message.searches.map(SearchActivity::toWire))
    }

    fun message(message: AgentMessage): Map<String, Any?> = when (message) {
        is AgentMessage.User -> mapOf(AgentField.ROLE to AgentRole.USER, AgentField.CONTENT to message.content)
        is AgentMessage.Assistant -> buildMap {
            put(AgentField.ROLE, AgentRole.ASSISTANT)
            put(AgentField.CONTENT, message.content)
            if (message.toolCalls.isNotEmpty()) put(AgentField.TOOL_CALLS, message.toolCalls.map(::toolCall))
            message.state?.let { put(AgentField.STATE, it) }
        }
        is AgentMessage.Tool -> mapOf(
            AgentField.ROLE to AgentRole.TOOL,
            AgentField.TOOL_CALL_ID to message.toolCallId,
            AgentField.CONTENT to message.content,
        )
        is AgentMessage.RunReport -> mapOf(
            AgentField.ROLE to AgentRole.SYSTEM,
            AgentField.NAME to AgentValue.RUN_REPORT,
            AgentField.CONTENT to message.content,
        )
    }

    fun readMessage(raw: Any?): AgentMessage? {
        val map = raw as? Map<*, *> ?: return null
        return when (map[AgentField.ROLE]) {
            AgentRole.USER -> (map[AgentField.CONTENT] as? String)?.let(AgentMessage::User)
            AgentRole.TOOL -> {
                val id = (map[AgentField.TOOL_CALL_ID] as? String)?.takeIf(String::isNotEmpty) ?: return null
                val content = map[AgentField.CONTENT] as? String ?: return null
                AgentMessage.Tool(id, content)
            }
            AgentRole.SYSTEM -> {
                if (map[AgentField.NAME] != AgentValue.RUN_REPORT) return null
                (map[AgentField.CONTENT] as? String)?.let(AgentMessage::RunReport)
            }
            AgentRole.ASSISTANT -> {
                val content = map[AgentField.CONTENT]
                if (content != null && content !is String) return null
                val state = map[AgentField.STATE]
                if (state != null && state !is String) return null
                val calls = when (val raw = map[AgentField.TOOL_CALLS]) {
                    null -> emptyList()
                    is List<*> -> raw.map { readToolCall(it) ?: return null }
                    else -> return null
                }
                if (content == null && calls.isEmpty()) return null
                val searches = (map[ActivityField.ACTIVITIES] as? List<*>).orEmpty().mapNotNull(SearchActivity::read)
                AgentMessage.Assistant(content as String?, calls, state as String?, searches)
            }
            else -> null
        }
    }

    fun toolCall(call: ToolCall): Map<String, Any?> = mapOf(
        AgentField.ID to call.id,
        AgentField.TYPE to AgentValue.FUNCTION,
        AgentField.FUNCTION to mapOf(AgentField.NAME to call.name, AgentField.ARGUMENTS to call.arguments),
    )

    fun readToolCall(raw: Any?): ToolCall? {
        val map = raw as? Map<*, *> ?: return null
        val id = (map[AgentField.ID] as? String)?.takeIf(String::isNotEmpty) ?: return null
        if (map[AgentField.TYPE] != AgentValue.FUNCTION) return null
        val function = map[AgentField.FUNCTION] as? Map<*, *> ?: return null
        val name = (function[AgentField.NAME] as? String)?.takeIf(String::isNotEmpty) ?: return null
        val arguments = function[AgentField.ARGUMENTS] as? String ?: return null
        return ToolCall(id, name, arguments)
    }
}

internal class TurnRequest(
    private val requestId: String,
    private val sessionId: String,
    private val messages: List<AgentMessage>,
    private val context: TurnContext,
    private val functions: List<PublishedFunction> = emptyList(),
) {
    fun toWire(): Map<String, Any?> = linkedMapOf<String, Any?>(
        AgentField.REQUEST_ID to requestId,
        AgentField.SESSION_ID to sessionId,
        AgentField.STREAM to true,
        AgentField.MESSAGES to messages.map(AgentWire::message),
        AgentField.CONTEXT to context.toWire(),
    ).apply {
        val offered = FunctionWire.list(functions)
        if (offered.isNotEmpty()) put(FunctionField.FUNCTIONS, offered)
    }
}
