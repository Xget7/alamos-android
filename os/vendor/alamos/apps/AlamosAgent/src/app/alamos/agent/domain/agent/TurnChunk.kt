package app.alamos.agent.domain.agent

import app.alamos.agent.domain.json.JsonError
import app.alamos.agent.domain.json.JsonText

internal sealed interface StreamEvent {
    data object Done : StreamEvent

    data class Failure(val code: String?, val message: String?) : StreamEvent

    data class Chunk(
        val id: String?,
        val text: String?,
        val toolCalls: List<ToolCall>,
        val state: String?,
        val finish: FinishReason?,
        val usage: Map<String, Any?>?,
        val model: String?,
        val visual: String?,
        val search: SearchActivity? = null,
    ) : StreamEvent
}

internal object TurnChunk {
    private const val FIRST_CHOICE = 0L

    fun read(data: String): StreamEvent? {
        if (data == AgentValue.DONE) return StreamEvent.Done
        val root = try {
            JsonText.read(data)
        } catch (_: JsonError) {
            return null
        } as? Map<*, *> ?: return null
        if (root.containsKey(AgentField.ERROR)) {
            val error = root[AgentField.ERROR] as? Map<*, *> ?: return null
            return StreamEvent.Failure(error[AgentField.CODE] as? String, error[AgentField.MESSAGE] as? String)
        }
        if (root[AgentField.OBJECT] != AgentValue.CHUNK_OBJECT) return null
        val choices = root[AgentField.CHOICES] as? List<*> ?: return null
        val choice = choices.firstOrNull { (it as? Map<*, *>)?.get(AgentField.INDEX) == FIRST_CHOICE } as? Map<*, *>
        val delta = when (val raw = choice?.get(AgentField.DELTA)) {
            null -> emptyMap<String, Any?>()
            is Map<*, *> -> raw
            else -> return null
        }
        val role = delta[AgentField.ROLE]
        if (role != null && role != AgentRole.ASSISTANT) return null
        val text = delta[AgentField.CONTENT]
        if (text != null && text !is String) return null
        val state = delta[AgentField.STATE]
        if (state != null && state !is String) return null
        val calls = when (val raw = delta[AgentField.TOOL_CALLS]) {
            null -> emptyList()
            is List<*> -> raw.map { AgentWire.readToolCall(it) ?: return null }
            else -> return null
        }
        val finish = when (val raw = choice?.get(AgentField.FINISH_REASON)) {
            null -> null
            else -> FinishReason.entries.firstOrNull { it.wire == raw } ?: return null
        }
        val alamos = root[AgentField.ALAMOS] as? Map<*, *>
        val execution = alamos?.get(AgentField.EXECUTION) as? Map<*, *>
        return StreamEvent.Chunk(
            id = root[AgentField.ID] as? String,
            text = text as String?,
            toolCalls = calls,
            state = state as String?,
            finish = finish,
            usage = (root[AgentField.USAGE] as? Map<*, *>)?.entries?.associate { (key, value) -> key.toString() to value },
            model = alamos?.get(AgentField.MODEL) as? String,
            visual = execution?.get(AgentField.VISUAL) as? String,
            search = SearchActivity.read(delta[ActivityField.ACTIVITY]),
        )
    }
}
