package app.alamos.agent.ui.task

import app.alamos.agent.domain.agent.ActivityField
import app.alamos.agent.domain.agent.AgentMessage
import app.alamos.agent.domain.agent.PageText
import app.alamos.agent.domain.agent.SearchActivity
import app.alamos.agent.domain.agent.SearchStatus
import app.alamos.agent.domain.agent.TaskResultStatus
import app.alamos.agent.domain.agent.ToolCall
import app.alamos.agent.domain.agent.ToolField
import app.alamos.agent.domain.agent.ToolName
import app.alamos.agent.domain.agent.ToolText
import app.alamos.agent.domain.agent.WebAddress
import app.alamos.agent.domain.json.JsonText
import app.alamos.agent.domain.planner.read.ReadToolText
import app.alamos.task.ActivityKind
import app.alamos.task.ActivityState
import app.alamos.task.Message
import app.alamos.task.ReadReceipt
import app.alamos.task.ToolActivity
import app.alamos.task.WebActivity
import app.alamos.task.WebKind
import app.alamos.task.WebLink
import app.alamos.task.WebState
import app.alamos.task.WorkSpan

internal class ChatThread {
    private val settled = mutableListOf<Message>()

    /** A message of the user that came while Alamos wrote. Its rows stay below the text that it did not ask for. */
    private val waiting = mutableListOf<Message>()
    private val writing = StringBuilder()

    /** The call of a task that continues after its turn. */
    private var detached: String? = null
    private var serial = 0
    private var writingKey = ""

    var messages: List<Message> = emptyList()
        private set

    var read: ReadReceipt? = null
        private set

    val streaming: Boolean get() = writing.isNotBlank()

    fun reset(next: List<Message>, read: ReadReceipt? = null) {
        settled.clear()
        settled += next
        waiting.clear()
        detached = null
        writing.clear()
        serial = next.size
        this.read = read?.takeIf { next.getOrNull(it.message)?.fromUser == true }
        publish()
    }

    fun received(at: Long) {
        val index = settled.indexOfLast { it.fromUser }
        if (index >= 0) read = ReadReceipt(index, at)
    }

    fun user(text: String, at: Long? = null) {
        close()
        val chosen = settled.asReversed().asSequence().takeWhile { !it.fromUser }
            .flatMap { it.tools.asSequence() }.flatMap { it.candidates.asSequence() }
            .firstOrNull { text == it.label + " (" + it.packageName + ")" }
        settled += Message(fromUser = true, text = chosen?.label ?: text, key = key(MESSAGE))
        if (at != null) settled += Message(fromUser = false, text = "", key = key(WORK), work = WorkSpan(at))
        publish()
    }

    /** The last message of the user waits until [resume], and what Alamos writes goes above it. */
    fun hold() {
        val from = settled.indexOfLast { it.fromUser }
        if (waiting.isNotEmpty() || from < 0) return
        waiting += settled.removeAt(from)
        if (settled.getOrNull(from)?.work != null) waiting += settled.removeAt(from)
        publish()
    }

    fun resume() {
        if (waiting.isEmpty()) return
        close()
        settled += waiting
        waiting.clear()
        publish()
    }

    fun write(delta: String) {
        if (writing.isEmpty()) writingKey = key(MESSAGE)
        writing.append(delta)
        publish()
    }

    fun tools(calls: List<ToolCall>) {
        close()
        settled.removeAll { row -> row.tools.singleOrNull()?.web?.let { it.kind == WebKind.SEARCH && it.state == WebState.RUNNING } == true }
        val (pages, others) = calls.partition { it.name in ToolName.BROWSER }
        for (call in others) {
            settled += Message(false, "", listOf(ToolActivity(call.id, call.name, kind = kindOf(call.name), detail = requestOf(call))), CALL + call.id)
        }
        for (call in pages) {
            val web = WebActivity(WebKind.PAGE, WebState.RUNNING, address(call))
            settled += Message(false, "", listOf(ToolActivity(call.id, call.name, web = web)), CALL + call.id)
        }
        publish()
    }

    fun search(activity: SearchActivity) {
        val index = rowOf(activity.id).takeIf { it > settled.indexOfLast(Message::fromUser) } ?: NO_ROW
        val earlier = settled.getOrNull(index)?.tools?.single()?.web
        val web = WebActivity(
            WebKind.SEARCH,
            when (activity.status) {
                SearchStatus.STARTED -> WebState.RUNNING
                SearchStatus.DONE -> WebState.DONE
                SearchStatus.FAILED -> WebState.FAILED
            },
            activity.query.ifEmpty { earlier?.detail.orEmpty() },
            activity.sources.map { WebLink(it.title, it.url) }.ifEmpty { earlier?.links.orEmpty() },
        )
        val row = Message(false, "", listOf(ToolActivity(activity.id, ActivityField.WEB_SEARCH, web = web)), CALL + activity.id)
        if (index < 0) {
            close()
            settled += row
        } else {
            settled[index] = row
        }
        publish()
    }

    fun result(message: AgentMessage.Tool) {
        val index = rowOf(message.toolCallId)
        if (index < 0) return
        val row = settled[index]
        val data = runCatching { JsonText.read(message.content) }.getOrNull() as? Map<*, *>
        val web = row.tools.singleOrNull()?.web
        if (web != null) {
            val text = data?.get(ToolField.TEXT) as? String
            val source = text?.takeIf { data[ToolField.OK] == true }?.let(PageText::source)
            val next = when {
                source != null -> web.copy(state = WebState.DONE, detail = source.url, links = listOf(WebLink(source.title, source.url)))
                text == ToolText.STOPPED_BY_USER -> web.copy(state = WebState.STOPPED)
                else -> web.copy(state = WebState.FAILED)
            }
            settled[index] = row.copy(tools = listOf(row.tools.single().copy(web = next)))
            return publish()
        }
        val text = (data?.get(ToolField.TEXT) ?: data?.get(ToolField.REASON)) as? String
        val status = data?.get(ToolField.STATUS) as? String
        if (status == TaskResultStatus.RUNNING.wire) {
            detached = message.toolCallId
            return
        }
        val state = when {
            text == ToolText.STOPPED_BY_USER || status in STOPPED_TASK -> ActivityState.STOPPED
            status == TaskResultStatus.CONFIRMED.wire || (status == null && data?.get(ToolField.OK) == true) -> ActivityState.DONE
            status == TaskResultStatus.NOT_CONFIRMED.wire -> ActivityState.NOT_CONFIRMED
            else -> ActivityState.FAILED
        }
        val answer = (text ?: status).orEmpty().trim().take(MAX_DETAIL)
        settled[index] = row.copy(
            tools = row.tools.map { tool ->
                if (tool.id != message.toolCallId) tool
                else tool.copy(state = state, candidates = if (tool.kind == ActivityKind.APPS_FIND && state == ActivityState.DONE)
                    (data?.get(ToolField.CANDIDATES) as? List<*>).orEmpty().mapNotNull {
                        val entry = it as? Map<*, *> ?: return@mapNotNull null
                        val pkg = entry[ToolField.PACKAGE] as? String ?: return@mapNotNull null
                        val label = entry[ToolField.LABEL] as? String ?: return@mapNotNull null
                        app.alamos.task.AppOption(label, pkg)
                    } else emptyList(), detail = listOf(tool.detail, answer).filter(String::isNotEmpty).joinToString("\n"))
            },
        )
        publish()
    }

    /** The end of the task that continued after its turn. */
    fun taskEnded(content: String) {
        val call = detached ?: return
        detached = null
        result(AgentMessage.Tool(call, content))
    }

    fun end(stopped: Boolean, at: Long? = null, replied: Boolean = false) {
        close()
        val web = if (stopped) WebState.STOPPED else WebState.FAILED
        val other = when {
            stopped -> ActivityState.STOPPED
            replied -> ActivityState.DONE
            else -> ActivityState.FAILED
        }
        settled.replaceAll { row ->
            val span = row.work
            if (span != null) return@replaceAll if (span.endedAt == null && at != null) row.copy(work = span.copy(endedAt = at)) else row
            val tool = row.tools.singleOrNull() ?: return@replaceAll row
            val page = tool.web
            when {
                page != null && page.state == WebState.RUNNING -> row.copy(tools = listOf(tool.copy(web = page.copy(state = web))))
                page == null && tool.state == ActivityState.RUNNING && tool.id != detached -> row.copy(tools = listOf(tool.copy(state = other)))
                else -> row
            }
        }
        publish()
    }

    fun settle() {
        close()
        publish()
    }

    private fun rowOf(id: String) = settled.indexOfLast { row -> row.tools.any { it.id == id } }

    private fun address(call: ToolCall): String {
        val arguments = runCatching { JsonText.read(call.arguments) }.getOrNull() as? Map<*, *>
        return (arguments?.get(ToolField.URL) as? String)?.trim()?.takeIf(WebAddress::opens).orEmpty()
    }

    private fun requestOf(call: ToolCall): String =
        listOf(call.name, call.arguments.trim().takeUnless { it == NO_ARGUMENTS }.orEmpty().take(MAX_DETAIL))
            .filter(String::isNotEmpty).joinToString("\n")

    private fun key(kind: String) = kind + serial++

    private fun close() {
        if (writing.isNotBlank()) settled += written()
        writing.clear()
    }

    private fun written() = Message(fromUser = false, text = writing.toString().trim(), key = writingKey)

    private fun publish() {
        messages = if (writing.isBlank()) settled + waiting else settled + written() + waiting
    }

    companion object {
        private const val NO_ROW = -1
        private const val MESSAGE = "m"
        private const val WORK = "w"
        private const val CALL = "c:"
        private const val NO_ARGUMENTS = "{}"
        private const val MAX_DETAIL = 600
        private val STOPPED_TASK = setOf(TaskResultStatus.STOPPED.wire, TaskResultStatus.CONSENT_DECLINED.wire)

        fun kindOf(tool: String): ActivityKind = when (tool) {
            ReadToolText.RESOLVE_APPS -> ActivityKind.APPS_FIND
            ReadToolText.GET_DEFAULT_APPS -> ActivityKind.DEFAULT_APPS
            ReadToolText.READ_NOTIFICATION_TEXT -> ActivityKind.NOTIFICATIONS
            ReadToolText.GET_FOREGROUND_APP -> ActivityKind.FOREGROUND_APP
            ReadToolText.GET_LAST_LOCATION -> ActivityKind.LOCATION
            ReadToolText.LIST_SAVED_WIFI_NETWORKS -> ActivityKind.WIFI_LIST
            ReadToolText.LIST_ACCOUNTS -> ActivityKind.ACCOUNTS
            ToolName.START_TASK -> ActivityKind.TASK_START
            ToolName.STOP_TASK -> ActivityKind.TASK_STOP
            else -> ActivityKind.OTHER
        }

        fun of(session: List<AgentMessage>): List<Message> {
            val thread = ChatThread()
            for (message in session) {
                when (message) {
                    is AgentMessage.User -> thread.user(message.content)
                    is AgentMessage.Assistant -> {
                        message.searches.forEach(thread::search)
                        message.content?.let(thread::write)
                        thread.settle()
                        if (message.toolCalls.isNotEmpty()) thread.tools(message.toolCalls)
                    }
                    is AgentMessage.Tool -> thread.result(message)
                    is AgentMessage.RunReport -> thread.taskEnded(message.content)
                }
            }
            thread.detached = null
            thread.end(stopped = true)
            return thread.messages
        }
    }
}
