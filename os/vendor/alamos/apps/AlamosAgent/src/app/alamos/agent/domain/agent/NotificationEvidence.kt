package app.alamos.agent.domain.agent

import app.alamos.agent.domain.json.JsonText
import app.alamos.agent.domain.planner.read.ReadToolText

internal object NotificationEvidence {
    private val reference = Regex("""^\[notification:(n[0-9]+)] """)

    fun bind(purposes: List<String?>, session: List<AgentMessage>): Map<Int, String>? {
        val requested = purposes.mapIndexedNotNull { index, purpose ->
            reference.find(purpose.orEmpty())?.let { index to it.groupValues[1] }
        }
        if (requested.isEmpty()) return emptyMap()
        val reads = mutableSetOf<String>()
        val lines = mutableMapOf<String, String>()
        for (message in session.drop(session.indexOfLast { it is AgentMessage.User } + 1)) {
            when (message) {
                is AgentMessage.Assistant -> message.toolCalls.filter { it.name == ReadToolText.READ_NOTIFICATION_TEXT }
                    .mapTo(reads) { it.id }
                is AgentMessage.Tool -> if (reads.remove(message.toolCallId)) {
                    val result = runCatching { JsonText.read(message.content) }.getOrNull() as? Map<*, *> ?: continue
                    if (result[ToolField.OK] != true) continue
                    val text = result[ToolField.TEXT] as? String ?: continue
                    for (line in text.lineSequence()) {
                        if (line.length <= 1024 && (line.endsWith(" shown") || line.endsWith(" dismissed"))) {
                            lines[line.substringBefore(' ')] = line
                        }
                    }
                }
                else -> Unit
            }
        }
        return requested.associate { (index, id) -> index to (lines[id] ?: return null) }
    }
}
