package app.alamos.agent.domain.agent

internal data class ToolCall(val id: String, val name: String, val arguments: String)

internal sealed interface AgentMessage {
    data class User(val content: String) : AgentMessage

    data class Assistant(
        val content: String?,
        val toolCalls: List<ToolCall>,
        val state: String?,
        val searches: List<SearchActivity> = emptyList(),
    ) : AgentMessage

    data class Tool(val toolCallId: String, val content: String) : AgentMessage

    data class RunReport(val content: String) : AgentMessage
}

internal enum class FinishReason(val wire: String) {
    STOP("stop"),
    TOOL_CALLS("tool_calls"),
    LENGTH("length"),
}
