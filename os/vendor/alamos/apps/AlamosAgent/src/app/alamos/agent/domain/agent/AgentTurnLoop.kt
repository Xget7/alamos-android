package app.alamos.agent.domain.agent

import app.alamos.agent.domain.function.PublishedFunction
import app.alamos.agent.domain.orchestrator.ServiceErrors
import app.alamos.agent.domain.orchestrator.ServiceMessage
import app.alamos.agent.domain.orchestrator.ServiceMessages
import app.alamos.agent.domain.orchestrator.UserRequest
import app.alamos.agent.domain.planner.read.LockScreen
import app.alamos.agent.domain.planner.read.Planning
import java.util.UUID
import java.util.concurrent.Executor
import java.util.concurrent.RejectedExecutionException

internal object TurnLimits {
    const val MAX_ROUNDS = 16
}

internal sealed interface TurnEnd {
    data class Replied(val text: String) : TurnEnd

    data class Failed(val cause: String) : TurnEnd

    data object Stopped : TurnEnd

    data object Locked : TurnEnd

    data object Busy : TurnEnd

    data object Unsaved : TurnEnd

    data object TaskRunning : TurnEnd
}

internal sealed interface TurnEvent {
    val requestId: String

    data class Received(override val requestId: String) : TurnEvent

    data class Text(override val requestId: String, val delta: String) : TurnEvent

    data class Tools(override val requestId: String, val calls: List<ToolCall>) : TurnEvent {
        val names: List<String> get() = calls.map(ToolCall::name)
    }

    data class Search(override val requestId: String, val activity: SearchActivity) : TurnEvent

    data class ToolResult(override val requestId: String, val result: AgentMessage.Tool) : TurnEvent

    data class Round(override val requestId: String, val model: String?, val usage: Map<String, Any?>?) : TurnEvent

    /** The loop starts to answer again, with the end of a task that continued after its turn. */
    data class Reporting(override val requestId: String) : TurnEvent

    /** The end of a task that continued after its turn, as its tool result. */
    data class TaskEnded(override val requestId: String, val content: String) : TurnEvent

    data class Ended(override val requestId: String, val end: TurnEnd) : TurnEvent
}

internal interface AgentTurns {
    fun send(request: UserRequest)

    fun cancel()

    /** Stops the open turn. The next message starts the session of this task. */
    fun newSession(id: String)

    /** Stops the open turn. The next message continues this stored session. */
    fun openSession(id: String)
}

internal class AgentTurnLoop(
    private val sessions: AgentSessions,
    private val link: TurnStreamPost,
    private val tools: AgentTools,
    private val context: (UserRequest) -> TurnContext,
    private val lockScreen: LockScreen,
    private val messages: ServiceMessages,
    private val owner: Executor,
    private val deliver: Executor,
    private val listener: (TurnEvent) -> Unit,
    private val ids: () -> String = { UUID.randomUUID().toString() },
    private val functions: () -> List<PublishedFunction> = { emptyList() },
    private val faults: (TurnFault) -> Unit = {},
    private val permissionRequest: ((PermissionRequest) -> String)? = null,
) : AgentTurns {
    private sealed interface Phase {
        data object Idle : Phase

        class Streaming(val requestId: String) : Phase {
            var handle: Planning? = null
            val text = StringBuilder()
            val calls = mutableListOf<ToolCall>()
            var state: String? = null
            var finish: FinishReason? = null
            var model: String? = null
            var visual: String? = null
            var usage: Map<String, Any?>? = null
            val searches = LinkedHashMap<String, SearchActivity>()
        }

        class Dispatching(val slots: List<Slot>) : Phase {
            var queued: UserRequest? = null
            var stopping = false
        }
    }

    private class Slot(val call: ToolCall) {
        var handle: Planning? = null
        var started = false
        var result: String? = null
    }

    /** The session that replaces this one when the open turn ends, and the message that waits for it. */
    private class NextSession(val id: String, val stored: Boolean) {
        var message: UserRequest? = null
    }

    private var session: AgentSession? = null
    private var phase: Phase = Phase.Idle
    private var request: UserRequest? = null
    private var rounds = 0
    private var replied = false
    private var detached: Slot? = null
    private val reports = mutableListOf<String>()
    private var nextSession: NextSession? = null
    private var unread = false

    override fun send(request: UserRequest) = onOwner { receive(request) }

    override fun cancel() = onOwner {
        nextSession?.let { session ->
            session.message?.let { emit(TurnEvent.Ended(it.id.key, TurnEnd.Stopped)) }
            session.message = null
        }
        stop()
    }

    override fun newSession(id: String) = change(NextSession(id, stored = false))

    override fun openSession(id: String) = change(NextSession(id, stored = true))

    private fun change(session: NextSession) = onOwner {
        nextSession = session
        if (phase === Phase.Idle) enterNext() else stop()
    }

    private fun enterNext() {
        val entered = nextSession ?: return
        nextSession = null
        if (entered.stored) select(entered.id) else startSession(entered.id)
        entered.message?.let(::receive)
    }

    private fun receive(next: UserRequest) {
        nextSession?.let { session ->
            if (session.message == null) session.message = next
            else emit(TurnEvent.Ended(next.id.key, TurnEnd.Busy))
            return
        }
        when (val current = phase) {
            Phase.Idle -> {
                if (!appendUser(next)) return emit(TurnEvent.Ended(next.id.key, TurnEnd.Unsaved))
                request = next
                rounds = 0
                post()
            }
            is Phase.Streaming -> emit(TurnEvent.Ended(next.id.key, TurnEnd.Busy))
            is Phase.Dispatching -> {
                val task = current.slots.firstOrNull { it.call.name == ToolName.START_TASK && it.started && it.result == null }
                val earlier = request
                if (task == null || earlier == null || current.queued != null || current.stopping || detached != null) {
                    return emit(TurnEvent.Ended(next.id.key, TurnEnd.Busy))
                }
                task.result = ToolResults.task(TaskResultStatus.RUNNING)
                detached = task
                current.queued = next
                request = next
                emit(TurnEvent.Ended(earlier.id.key, TurnEnd.TaskRunning))
                advance(current)
            }
        }
    }

    private fun stop() {
        when (val current = phase) {
            Phase.Idle -> Unit
            is Phase.Streaming -> {
                close(current)
                end(TurnEnd.Stopped)
            }
            is Phase.Dispatching -> {
                if (current.stopping) return
                current.stopping = true
                for (slot in current.slots) {
                    if (slot.result != null) continue
                    if (slot.call.name != ToolName.START_TASK) slot.result = ToolResults.stoppedByUser(slot.call)
                    slot.handle?.cancel()
                }
                advance(current)
            }
        }
    }

    private fun post() {
        val current = request ?: return end(TurnEnd.Failed(messages.text(ServiceMessage.CONTEXT_FAILED)))
        val turnContext = try {
            if (lockScreen.shows()) return end(TurnEnd.Locked)
            if (rounds == 0 && unread && permissionRequest != null) {
                PermissionRequest.parse(current.text)?.let { command ->
                    unread = false
                    emit(TurnEvent.Received(current.id.key))
                    val reply = if (detached != null) "Wait for the current task to finish."
                        else permissionRequest.invoke(command)
                    append(AgentMessage.Assistant(reply, emptyList(), null))
                    emit(TurnEvent.Text(current.id.key, reply))
                    return end(TurnEnd.Replied(reply))
                }
            }
            context(current)
        } catch (_: RuntimeException) {
            return end(TurnEnd.Failed(messages.text(ServiceMessage.CONTEXT_FAILED)))
        }
        val open = loaded()
        rounds++
        val streaming = Phase.Streaming(AgentValue.REQUEST_PREFIX + ids())
        phase = streaming
        val body = TurnRequest(streaming.requestId, open.id, open.messages, turnContext, functions()).toWire()
        val handle = try {
            link.stream(body) { signal -> onOwner { receive(streaming, signal) } }
        } catch (_: RuntimeException) {
            return end(TurnEnd.Failed(messages.text(ServiceMessage.UNREACHABLE)))
        }
        if (phase === streaming) streaming.handle = handle else handle.cancel()
    }

    private fun receive(streaming: Phase.Streaming, signal: StreamSignal) {
        if (phase !== streaming) return
        when (signal) {
            is StreamSignal.Data -> read(streaming, TurnChunk.read(signal.text))
            StreamSignal.Closed -> fail(streaming, TurnFault.CLOSE_WITHOUT_DONE, ServiceMessage.STREAM_CUT)
            is StreamSignal.Failed -> fail(streaming, signal.cause)
        }
    }

    private fun read(streaming: Phase.Streaming, event: StreamEvent?) {
        when (event) {
            null -> fail(streaming, TurnFault.UNREADABLE_EVENT, ServiceMessage.BAD_RESPONSE)
            StreamEvent.Done -> {
                close(streaming)
                finishRound(streaming)
            }
            is StreamEvent.Failure -> fail(streaming, messages.text(ServiceErrors.message(event.code)))
            is StreamEvent.Chunk -> {
                val text = event.text.orEmpty()
                val ids = streaming.calls.map(ToolCall::id) + event.toolCalls.map(ToolCall::id)
                val late = streaming.finish != null && (text.isNotEmpty() || event.toolCalls.isNotEmpty() || event.finish != null)
                val fault = when {
                    event.id != streaming.requestId -> TurnFault.FOREIGN_EVENT
                    late -> TurnFault.EVENT_AFTER_FINISH
                    ids.size != ids.toSet().size -> TurnFault.REPEATED_CALL
                    else -> null
                }
                if (fault != null) return fail(streaming, fault, ServiceMessage.BAD_RESPONSE)
                if (unread) {
                    unread = false
                    emit(TurnEvent.Received(streaming.key()))
                }
                streaming.calls += event.toolCalls
                streaming.state = event.state ?: streaming.state
                streaming.finish = event.finish ?: streaming.finish
                streaming.model = event.model ?: streaming.model
                streaming.visual = event.visual ?: streaming.visual
                streaming.usage = event.usage ?: streaming.usage
                event.search?.let { search ->
                    val merged = search.after(streaming.searches[search.id])
                    streaming.searches[search.id] = merged
                    emit(TurnEvent.Search(streaming.key(), merged))
                }
                if (text.isNotEmpty()) {
                    streaming.text.append(text)
                    emit(TurnEvent.Text(streaming.key(), text))
                }
            }
        }
    }

    private fun finishRound(streaming: Phase.Streaming) {
        val finish = streaming.finish
        val calls = streaming.calls.toList()
        if (finish == null || (finish == FinishReason.TOOL_CALLS) == calls.isEmpty()) {
            faults(if (finish == null) TurnFault.ROUND_WITHOUT_FINISH else TurnFault.FINISH_AGAINST_CALLS)
            return end(TurnEnd.Failed(messages.text(ServiceMessage.BAD_RESPONSE)))
        }
        val text = streaming.text.toString()
        append(AgentMessage.Assistant(if (calls.isNotEmpty() && text.isEmpty()) null else text, calls, streaming.state, streaming.searches.values.toList()))
        emit(TurnEvent.Round(streaming.key(), streaming.model, streaming.usage))
        if (calls.isNotEmpty()) emit(TurnEvent.Tools(streaming.key(), calls))
        when (finish) {
            FinishReason.STOP -> end(TurnEnd.Replied(text))
            FinishReason.LENGTH -> end(TurnEnd.Failed(messages.text(ServiceMessage.TRUNCATED)))
            FinishReason.TOOL_CALLS ->
                if (rounds >= TurnLimits.MAX_ROUNDS) {
                    calls.forEach { append(AgentMessage.Tool(it.id, ToolResults.refused(it, ToolText.ROUND_LIMIT))) }
                    end(TurnEnd.Failed(messages.text(ServiceMessage.ROUND_LIMIT)))
                } else {
                    dispatch(calls, streaming.visual)
                }
        }
    }

    private fun dispatch(calls: List<ToolCall>, visual: String?) {
        val current = request ?: return end(TurnEnd.Failed(messages.text(ServiceMessage.CONTEXT_FAILED)))

        if (calls.count { it.name == ToolName.START_TASK } > 1) {
            calls.forEach { append(AgentMessage.Tool(it.id, ToolResults.refused(it, ToolText.ONE_TASK))) }
            return post()
        }
        val dispatching = Phase.Dispatching(calls.map(::Slot))
        phase = dispatching
        val turn = ToolTurn(current, loaded().messages, visual)
        for (slot in dispatching.slots) {
            slot.handle = try {
                tools.call(slot.call, turn) { progress -> onOwner { progress(dispatching, slot, progress) } }
            } catch (_: RuntimeException) {
                slot.result = ToolResults.refused(slot.call, ToolText.CALL_FAILED)
                null
            }
        }
        advance(dispatching)
    }

    private fun progress(dispatching: Phase.Dispatching, slot: Slot, progress: ToolProgress) {
        if (slot === detached) {
            if (progress is ToolProgress.Done) {
                detached = null
                request?.let { emit(TurnEvent.TaskEnded(it.id.key, progress.content)) }
                report(progress.content)
            }
            return
        }
        if (phase !== dispatching || slot.result != null) return
        when (progress) {
            ToolProgress.Started -> slot.started = true
            is ToolProgress.Done -> {
                slot.result = progress.content
                advance(dispatching)
            }
        }
    }

    private fun advance(dispatching: Phase.Dispatching) {
        if (phase !== dispatching) return
        val results = dispatching.slots.map { slot -> slot.result?.let { AgentMessage.Tool(slot.call.id, it) } ?: return }
        results.forEach(::append)
        val queued = dispatching.queued
        when {
            queued != null && !appendUser(queued) -> end(TurnEnd.Unsaved)
            dispatching.stopping -> end(TurnEnd.Stopped)
            else -> {
                if (queued != null) rounds = 0
                post()
            }
        }
    }

    private fun report(content: String) {
        if (phase !== Phase.Idle) {
            reports += content
            return
        }
        append(AgentMessage.RunReport(content))
        postReport()
    }

    private fun postReport() {
        if (!replied || rounds >= TurnLimits.MAX_ROUNDS) return
        rounds = 0
        request?.let { emit(TurnEvent.Reporting(it.id.key)) }
        post()
    }

    private fun end(result: TurnEnd) {
        phase = Phase.Idle
        try {
            tools.release()
        } catch (_: RuntimeException) {
        }
        request?.let { emit(TurnEvent.Ended(it.id.key, result)) }
        replied = result is TurnEnd.Replied
        if (nextSession != null) return enterNext()
        if (reports.isEmpty()) return
        reports.forEach { append(AgentMessage.RunReport(it)) }
        reports.clear()
        postReport()
    }

    private fun fail(streaming: Phase.Streaming, fault: TurnFault, message: ServiceMessage) {
        faults(fault)
        fail(streaming, messages.text(message))
    }

    private fun fail(streaming: Phase.Streaming, cause: String) {
        close(streaming)
        end(TurnEnd.Failed(cause))
    }

    private fun close(streaming: Phase.Streaming) {
        streaming.handle?.cancel()
        streaming.handle = null
    }

    private fun select(id: String) {
        try {
            sessions.select(id)
        } catch (_: RuntimeException) {
            return
        }
        reset(null)
    }

    private fun startSession(id: String) {
        try {
            sessions.clear()
        } catch (_: RuntimeException) {
        }
        reset(AgentSession(ChatLinks.sessionOf(id), emptyList()))
    }

    private fun reset(next: AgentSession?) {
        session = next
        request = null
        detached = null
        reports.clear()
        rounds = 0
        replied = false
        unread = false
    }

    private fun loaded(): AgentSession = session ?: run {
        val stored = try {
            sessions.current()
        } catch (_: RuntimeException) {
            null
        }
        (stored?.repaired() ?: AgentSession(AgentValue.SESSION_PREFIX + ids(), emptyList())).also { session = it }
    }

    private fun appendUser(next: UserRequest): Boolean {
        val updated = loaded().with(AgentMessage.User(next.text)).trimmed()
        try {
            sessions.save(updated)
        } catch (_: RuntimeException) {
            return false
        }
        session = updated
        unread = true
        return true
    }

    private fun append(message: AgentMessage) {
        val updated = loaded().with(message).trimmed()
        session = updated
        request?.let { current ->
            if (message is AgentMessage.Tool) emit(TurnEvent.ToolResult(current.id.key, message))
        }
        try {
            sessions.save(updated)
        } catch (_: RuntimeException) {
        }
    }

    private fun Phase.Streaming.key(): String = request?.id?.key ?: requestId

    private fun emit(event: TurnEvent) {
        try {
            deliver.execute { listener(event) }
        } catch (_: RejectedExecutionException) {
        }
    }

    private fun onOwner(block: () -> Unit) {
        try {
            owner.execute(block)
        } catch (_: RejectedExecutionException) {
        }
    }
}
