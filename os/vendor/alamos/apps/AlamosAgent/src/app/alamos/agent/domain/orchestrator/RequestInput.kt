package app.alamos.agent.domain.orchestrator

internal enum class InputSource(val wire: String) {
    VOICE("voice"),
    CHAT("chat"),
}

internal data class RequestId(val source: InputSource, val value: String) {
    init {
        require(value.isNotBlank())
    }

    val key: String get() = source.name + KEY_SEPARATOR + value

    private companion object {
        const val KEY_SEPARATOR = ':'
    }
}

internal data class UserRequest(
    val id: RequestId,
    val text: String,
    val earlier: List<TaskTurn> = emptyList(),
    val intent: TaskIntent = TaskIntent.CONTINUE,
    val taskId: String? = null,
    val sessionId: String? = null,
    val screen: String? = null,
)

/**
 * One request from an entry point. The intent is not defaulted: each entry point
 * states whether it starts a task, answers a task or resumes a task.
 */
internal class RequestInput(
    private val id: RequestId,
    private val intent: TaskIntent,
    private val taskId: String? = null,
) {
    private var closed = false

    @Synchronized
    fun submit(finalText: String, screen: String? = null): UserRequest? {
        if (closed) return null
        closed = true
        val text = finalText.trim()
        return if (text.isEmpty()) null else UserRequest(id, text, intent = intent, taskId = taskId, screen = screen)
    }

    @Synchronized
    fun cancel() {
        closed = true
    }
}
