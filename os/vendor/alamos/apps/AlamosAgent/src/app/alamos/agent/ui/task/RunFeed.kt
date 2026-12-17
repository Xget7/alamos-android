package app.alamos.agent.ui.task

import app.alamos.agent.domain.agent.AgentMessage
import app.alamos.agent.domain.agent.AgentTask
import app.alamos.agent.domain.agent.AgentTurns
import app.alamos.agent.domain.agent.ChatLinks
import app.alamos.agent.domain.agent.TaskEnd
import app.alamos.agent.domain.agent.TaskPort
import app.alamos.agent.domain.agent.ToolName
import app.alamos.agent.domain.agent.ToolText
import app.alamos.agent.domain.agent.TurnEnd
import app.alamos.agent.domain.agent.TurnEvent
import app.alamos.agent.domain.command.Plan
import app.alamos.agent.domain.command.Step
import app.alamos.agent.domain.command.StepClass
import app.alamos.agent.domain.executor.ExecutorGoal
import app.alamos.agent.domain.executor.FailureReason
import app.alamos.agent.domain.executor.PlanOpener
import app.alamos.agent.domain.executor.RunControl
import app.alamos.agent.domain.executor.RunOutcome
import app.alamos.agent.domain.executor.RunProgress
import app.alamos.agent.domain.executor.TaskConsent
import app.alamos.agent.domain.orchestrator.Admission
import app.alamos.agent.domain.orchestrator.CheckResult
import app.alamos.agent.domain.orchestrator.MemoryTaskLedger
import app.alamos.agent.domain.orchestrator.PlannedRun
import app.alamos.agent.domain.orchestrator.ResultCheck
import app.alamos.agent.domain.orchestrator.TaskHistory
import app.alamos.agent.domain.orchestrator.TaskIntent
import app.alamos.agent.domain.orchestrator.TaskLedger
import app.alamos.agent.domain.orchestrator.TaskPresentation
import app.alamos.agent.domain.orchestrator.TaskRecord
import app.alamos.agent.domain.orchestrator.TurnRecord
import app.alamos.agent.domain.orchestrator.TurnState
import app.alamos.agent.domain.orchestrator.UserRequest
import app.alamos.agent.domain.planner.read.Planning
import app.alamos.task.ChatEntry
import app.alamos.task.Message
import app.alamos.task.ReadReceipt
import app.alamos.task.RideResult
import app.alamos.task.TaskEntry
import app.alamos.task.TaskState
import app.alamos.task.TaskStatus
import java.util.UUID
import java.util.concurrent.Executor

internal fun interface TaskStateListener {
    fun onState(state: TaskState?)
}

internal class RunFeed(
    opener: PlanOpener,
    private val states: RunTaskState,
    private val main: Executor,
    private val checker: ResultCheck? = null,
    discard: (String) -> Unit = {},
    ledger: TaskLedger = MemoryTaskLedger(),
    private val trace: TurnTrace? = null,
    private val allowAll: () -> Boolean = { false },
    private val clock: () -> Long = System::currentTimeMillis,
    private val archive: ChatArchive = ChatArchive.None,
    agent: (TaskPort, (TurnEvent) -> Unit) -> AgentTurns,
) {
    private val runs = RunControl(opener, main, discard)
    private val listeners = mutableListOf<TaskStateListener>()
    private var current: TaskState? = null
    private val history = TaskHistory(ledger, clock)
    private val thread = ChatThread()
    private var turn: OpenTurn? = null
    private var accepted: UserRequest? = null
    private var held: Held? = null
    private var card: Card? = null
    private var notice: Notice? = null
    private var title = ""
    private var loaded = false
    private var waiting: (() -> Unit)? = null
    private var chat: String? = null
    private var adopted: String? = null
    private var navigation = 0

    private val turns = agent(
        object : TaskPort {
            override fun start(task: AgentTask, started: () -> Unit, ended: (TaskEnd) -> Unit) = startTask(task, started, ended)

            override fun stop(): Boolean = stopTask()
        },
        ::onTurn,
    )

    val running: Boolean get() = turn != null || held != null || working

    /** The phone does a task, checks its result or waits for the user to accept it. Its chat stays open. */
    val working: Boolean get() = runs.running || card?.let { it.live || it.checking != null } == true

    val state: TaskState? get() = current

    fun observe(listener: TaskStateListener): AutoCloseable {
        listeners += listener
        val now = current
        main.execute { if (listener in listeners) listener.onState(now) }
        return AutoCloseable { listeners -= listener }
    }

    fun load(sessionId: String?, task: TaskRecord?, session: List<AgentMessage> = emptyList(), chatId: String? = null) {
        if (loaded) return
        loaded = true
        history.load(sessionId, task)
        if (task != null) {
            chat = chatId
            restore(task, session)
        }
        val next = waiting
        waiting = null
        next?.invoke()
    }

    fun ask(request: UserRequest, intent: TaskIntent = request.intent): Boolean {
        if (!loaded) {
            if (waiting != null) return false
            waiting = { ask(request, intent) }
            return true
        }
        if (held != null) return false
        val run = card?.takeIf { it.live }
        val open = turn
        val busy = if (run == null) open != null || running else open != null && open.request.id != run.request?.id
        if (busy) return false
        val settled = when {
            intent != TaskIntent.WAKE -> intent
            history.current != null -> TaskIntent.CONTINUE
            else -> TaskIntent.NEW
        }
        if (run != null && settled == TaskIntent.NEW) return false
        val reply = Message(fromUser = true, text = request.text)
        val before = history.current?.id
        return when (val admission = history.add(request, settled)) {
            is Admission.Replayed -> false
            is Admission.Stale -> run == null && refuse(request, reply, RunText.STALE_REPLY)
            is Admission.Unsaved -> run == null && refuse(request, reply, RunText.HISTORY_UNSAVED)
            is Admission.Accepted -> {
                val taskId = history.current?.id
                if (taskId != before && taskId != adopted) renew()
                adopted = null
                if (run == null) card = null
                thread.user(request.text, clock())
                send(admission.request)
                true
            }
        }
    }

    private fun refuse(request: UserRequest, reply: Message, cause: RunText): Boolean {
        show(states.refused(states.requestTitle(request.text), listOf(reply), cause), task = false)
        return false
    }

    private fun send(request: UserRequest) {
        notice = null
        title = states.requestTitle(request.text)
        turn = OpenTurn(request)
        navigation++
        render()
        trace?.sent(request.id.key)
        turns.send(request)
    }

    fun chats(done: (List<ChatEntry>) -> Unit) = archive.chats { saved ->
        done(saved.map { ChatEntry(it.id, it.title, it.updatedAt, current = it.id == chat) })
    }

    fun tasks(done: (List<TaskEntry>) -> Unit) = archive.tasks { saved -> done(saved.mapNotNull(::entryOf)) }

    fun open(chatId: String, done: (Boolean) -> Unit) {
        val asked = ++navigation
        if (chatId == chat && current != null) return done(true)
        if (working) return done(false)
        archive.open(chatId) { opened -> done(asked == navigation && take(opened)) }
    }

    fun openTask(entry: TaskEntry, done: (Boolean) -> Unit) {
        if (entry.id == history.current?.id && current != null) return done(true)
        open(entry.chat, done)
    }

    fun newChat(): Boolean {
        if (working) return false
        leaveTurn()
        turns.cancel()
        forget()
        return true
    }

    /** The user goes to another chat, so the open turn and the message that waits end here as stopped. */
    private fun leaveTurn() {
        turn?.let(::stopped)
        held?.let { stopped(it.request) }
        turn = null
        held = null
        accepted = null
    }

    /** A turn that reports a task already has its answer, and a task keeps the end of its run. */
    private fun stopped(open: OpenTurn) {
        if (!open.reports && card?.request?.id != open.request.id) stopped(open.request)
    }

    private fun stopped(request: UserRequest) = history.ended(request.id.key, RunOutcome.Stopped, 0)

    private fun take(opened: OpenedChat): Boolean {
        val session = opened.session
        val record = opened.task
        if (working || (session == null && record == null)) return false
        leaveTurn()
        runs.discardBrowse()
        val chatId = session?.id ?: ChatLinks.sessionOf(record?.id.orEmpty())
        if (session != null) turns.openSession(chatId) else turns.newSession(ChatLinks.taskOf(chatId))
        card = null
        notice = null
        chat = chatId
        history.select(record?.id)
        if (record == null) {
            adopted = ChatLinks.taskOf(chatId)
            history.adopt(ChatLinks.taskOf(chatId))
        } else {
            adopted = null
        }
        restore(record, session?.messages.orEmpty())
        return true
    }

    private fun entryOf(record: TaskRecord): TaskEntry? {
        val planned = record.turns.lastOrNull { it.plan != null } ?: return null
        val shown = current?.takeIf { record.id == history.current?.id && card != null }
        val status = shown?.status ?: when (planned.state) {
            TurnState.DONE -> when (planned.check) {
                is CheckResult.NotConfirmed, is CheckResult.Unchecked, CheckResult.Locked -> TaskStatus.INCOMPLETE
                else -> TaskStatus.DONE
            }
            TurnState.STOPPED -> TaskStatus.STOPPED
            TurnState.FAILED -> TaskStatus.INCOMPLETE
            TurnState.DISPATCHED, TurnState.PLANNED, TurnState.RUNNING -> TaskStatus.INTERRUPTED
        }
        val title = planned.presentation?.title ?: states.requestTitle(planned.text)
        val savedDetail = when (val check = planned.check) {
            is CheckResult.Confirmed -> check.summary
            is CheckResult.NotConfirmed -> check.summary
            is CheckResult.Unchecked -> check.cause
            else -> planned.reply ?: planned.presentation?.description.orEmpty()
        }
        val detail = (shown?.result as? app.alamos.task.SummaryResult)?.text
            ?: shown?.step?.takeIf { it.isNotBlank() } ?: savedDetail
        return TaskEntry(record.id, ChatLinks.sessionOf(record.id), title, status, planned.at, detail)
    }

    private fun renew() {
        runs.discardBrowse()
        val taskId = history.current?.id ?: UUID.randomUUID().toString()
        turns.newSession(taskId)
        chat = ChatLinks.sessionOf(taskId)
        adopted = null
        accepted = null
        card = null
        notice = null
        thread.reset(emptyList())
    }

    fun start(title: String, thread: List<Message>, plan: Plan): Boolean {
        if (running) return false
        val request = history.saved(title, plan) ?: return false
        renew()
        this.thread.reset(thread)
        val next = Card(title, plan, null, request, null)
        card = next
        return run(next, null)
    }

    fun restore(runId: String, plan: Plan) {
        if (running) return
        val record = history.current
        val past = record?.turns?.lastOrNull()?.takeIf { it.runId == runId || it.requestId == runId }
        val request = if (record != null && past != null) {
            history.planned(past.requestId, PlannedRun(runId, plan, past.presentation))
            record.request(past)
        } else {
            history.saved(states.recoveryTitle(), plan).also { renew() }
        }
        val next = Card(past?.presentation?.title ?: states.recoveryTitle(), plan, past?.presentation, request, null)
        if (past == null) thread.reset(emptyList())
        notice = null
        card = next
        run(next, runId)
    }

    fun action(id: String) {
        when (id) {
            RunTaskState.ACCEPT -> accept()
            RunTaskState.DECLINE -> decline()
        }
    }

    fun decline() = decline(card)

    private fun accept() {
        val target = card ?: return
        val ask = target.asking ?: return
        target.asking = null
        if (run(target, ask.runId, consent = TaskConsent.ORDER_OR_PAY)) {
            ask.started()
        } else {
            card = null
            report(target, TaskEnd.Refused(ToolText.TASK_OPEN))
        }
        render()
    }

    private fun decline(target: Card?) {
        if (target == null || target !== card || target.asking == null) return
        target.asking = null
        target.declined = true
        target.request?.let { history.ended(it.id.key, RunOutcome.Stopped, 0) }
        report(target, TaskEnd.Declined)
        render()
    }

    fun stop() {
        runs.discardBrowse()
        held?.stopped = true
        turns.cancel()
        stopRun(card)
    }

    fun dismissStopped(): Boolean {
        if (running || current?.status != TaskStatus.STOPPED) return false
        card = null
        notice = null
        if (thread.messages.isEmpty()) forget() else render()
        return true
    }

    fun close() {
        runs.discardBrowse()
        if (runs.running) return
        if (!running) return clear()
        stopRun(card)
        turns.cancel()
        forget()
    }

    fun clear() {
        if (running) return
        forget()
    }

    private fun forget() {
        navigation++
        runs.discardBrowse()
        turn = null
        held = null
        accepted = null
        card = null
        notice = null
        chat = null
        adopted = null
        thread.reset(emptyList())
        show(null)
    }

    private fun onTurn(event: TurnEvent) {
        val end = (event as? TurnEvent.Ended)?.end
        if (end == TurnEnd.TaskRunning) return
        if (end == TurnEnd.Busy) return hold(event.requestId)
        if (event is TurnEvent.TaskEnded) {
            thread.taskEnded(event.content)
            return render()
        }
        val key = event.requestId
        val known = accepted
        if (turn?.request?.id?.key == key) {
            accepted = turn?.request
        } else if (known?.id?.key != key) {
            return
        } else if (turn == null) {
            turn = OpenTurn(known, reports = true)
        }
        val open = turn?.takeIf { it.request.id.key == key }
        when (event) {
            // The report goes above a message that the user sent before this event came.
            is TurnEvent.Reporting -> if (open == null) thread.hold()
            is TurnEvent.Received -> history.received(key)?.let(thread::received)
            is TurnEvent.Text -> {
                open?.reads = false
                if (!thread.streaming) trace?.firstText(key)
                thread.write(event.delta)
            }
            is TurnEvent.Round -> {
                thread.settle()
                trace?.round(key, event.model)
            }
            is TurnEvent.Tools -> {
                if (event.names.any { it in ToolName.BROWSER }) trace?.firstActivity(key)
                thread.tools(event.calls)
                open?.reads = event.names.any { it != ToolName.START_TASK && it != ToolName.STOP_TASK }
            }
            is TurnEvent.Search -> {
                trace?.firstActivity(key)
                thread.search(event.activity)
            }
            is TurnEvent.ToolResult -> thread.result(event.result)
            is TurnEvent.TaskEnded -> Unit
            is TurnEvent.Ended -> {
                thread.end(stopped = event.end == TurnEnd.Stopped, at = clock(), replied = event.end is TurnEnd.Replied)
                thread.resume()
                trace?.ended(key, event.end)
                if (open != null) finish(open, event.end)
            }
        }
        render()
    }

    private fun hold(key: String) {
        val open = turn?.takeIf { it.request.id.key == key } ?: return
        held = Held(open.request)
        turn = null
        thread.hold()
        render()
    }

    private fun finish(open: OpenTurn, end: TurnEnd) {
        turn = null
        val key = open.request.id.key
        val ran = card?.takeIf { it.end != null && it.reported }
        val owns = card?.request?.id == open.request.id
        when (end) {
            is TurnEnd.Replied -> {
                if (ran != null) ran.closed = ran.closed || end.text.isNotBlank()
                if (!owns) history.replied(key, end.text)
            }
            is TurnEnd.Failed -> notice = Notice.Failed(end.cause)
            TurnEnd.Locked -> notice = Notice.Locked
            TurnEnd.Unsaved -> notice = Notice.Refused(RunText.HISTORY_UNSAVED)
            TurnEnd.Stopped -> {
                notice = Notice.Stopped
                stopped(open)
            }
            TurnEnd.Busy, TurnEnd.TaskRunning -> Unit
        }
        val next = held ?: return
        held = null
        if (next.stopped) {
            stopped(next.request)
            thread.end(stopped = true, at = clock())
        } else {
            send(next.request)
        }
    }

    private fun startTask(task: AgentTask, started: () -> Unit, ended: (TaskEnd) -> Unit): Planning? {
        if (runs.running || card?.checking != null) return null
        val open = turn?.takeIf { it.request.id == task.request.id }
        if (open == null && accepted?.id != task.request.id) return null
        val next = Card(task.presentation.title, task.plan, task.presentation, task.request, ended)
        card = next
        notice = null
        thread.settle()
        val runId = task.request.id.key + RUN_ID_SEPARATOR + task.callId
        val irreversible = task.plan.steps.any { it.stepClass == StepClass.IRREVERSIBLE }
        if (irreversible && !allowAll()) {
            next.asking = Ask(runId, started)
            render()
            return Planning { stopRun(next) }
        }
        val consent = if (irreversible) TaskConsent.ORDER_OR_PAY else TaskConsent.NONE
        if (!run(next, runId, consent = consent)) {
            card = null
            return null
        }
        started()
        return Planning { stopRun(next) }
    }

    private fun stopTask(): Boolean {
        if (runs.discardBrowse()) return true
        val target = card?.takeIf { runs.running || it.checking != null } ?: return false
        stopRun(target)
        return true
    }

    private fun stopRun(target: Card?) {
        if (target == null || target !== card) return
        if (target.asking != null) return decline(target)
        val checking = target.checking
        if (checking == null) {
            target.stopping = true
            return runs.stop()
        }
        checking.cancel()
        endUnchecked(target)
        render()
    }

    /** The user stopped the check, not the run. A run that failed keeps its failure. */
    private fun endUnchecked(target: Card) {
        if (target.progress.outcome == RunOutcome.Done) {
            target.checkStopped = true
            report(target, TaskEnd.Ran(RunOutcome.Done, CheckResult.Unchecked(states.checkStopped())))
        } else {
            report(target, ran(target.progress))
        }
    }

    private fun ran(progress: RunProgress, check: CheckResult? = null): TaskEnd.Ran {
        val outcome = checkNotNull(progress.outcome)
        return TaskEnd.Ran(
            outcome, check, progress.finalScreen.takeIf { outcome is RunOutcome.Failed || check != null },
            preview = progress.preview.takeIf { outcome == RunOutcome.Done },
        )
    }

    private fun run(next: Card, runId: String?, consent: TaskConsent = TaskConsent.NONE): Boolean {
        val request = next.request
        val plan = next.plan
        val check = checker.takeIf { request != null && Step.WaitCode !in plan.steps && plan.screens.isNotEmpty() && !plan.onlyShowsApps && !plan.previews }
        val key = request?.id?.key
        if (key != null) {
            history.planned(key, PlannedRun(runId ?: key, plan, next.presentation))
            history.running(key)
        }
        val goal = request?.let { ExecutorGoal.of(it.earlier.firstOrNull { turn -> turn.reply == null }?.request, it.text) }
        return runs.start(plan, runId ?: key, readFinal = check != null, userGoal = goal, consent = consent) { progress ->
            next.progress = progress
            val outcome = progress.outcome
            if (outcome != null && key != null) history.ended(key, outcome, progress.reached)
            when {
                outcome == null -> Unit
                plan.browse != null && outcome == RunOutcome.Done -> {
                    val result = progress.observations?.let { CheckResult.Confirmed(it) }
                        ?: CheckResult.Unchecked("No readable results. The app session ended.")
                    report(next, TaskEnd.Ran(outcome, result))
                }
                check != null && outcome == RunOutcome.Done && next.stopping -> endUnchecked(next)
                check != null && request != null && !next.stopping && (outcome == RunOutcome.Done || progress.mayShowResult(plan)) ->
                    verify(check, next, request, progress, outcome)
                else -> report(next, ran(progress))
            }
            if (card === next) render()
        }
    }

    private fun verify(check: ResultCheck, next: Card, request: UserRequest, progress: RunProgress, outcome: RunOutcome) {
        val pending = Checking(next, request.id.key)
        next.checking = pending
        pending.call = check.check(request, next.plan, outcome, progress.finalScreen) { result ->
            main.execute { pending.answer(result) }
        }
    }

    private fun report(target: Card, end: TaskEnd) {
        if (target.reported) return
        target.reported = true
        target.end?.invoke(if (end is TaskEnd.Ran) end.copy(calls = target.progress.calls) else end)
    }

    private inner class Checking(private val target: Card, private val key: String) {
        var call: Planning? = null

        fun cancel() {
            target.checking = null
            call?.cancel()
            runs.release()
        }

        fun answer(result: CheckResult) {
            if (target.checking !== this) return
            if (target.progress.outcome == RunOutcome.Done) return end(result)
            if (result is CheckResult.Confirmed) {
                runs.handOver { given ->
                    if (target.checking === this) {
                        val progress = target.progress.confirmed(target.plan, given)
                        target.progress = progress
                        history.ended(key, checkNotNull(progress.outcome), progress.reached)
                        end(result)
                    }
                }
            } else {
                runs.release()
                end(result)
            }
        }

        /** Only a run that is done keeps the check. A failed run shows its failure, and the planner also reads the check. */
        private fun end(result: CheckResult) {
            target.checking = null
            if (target.progress.outcome == RunOutcome.Done) {
                target.check = result
                history.checked(key, result)
            }
            report(target, ran(target.progress, result))
            if (card === target) render()
        }
    }

    private fun render() {
        val messages = thread.messages
        val shown = card
        val open = turn
        val pending = notice
        val state = when {
            shown != null -> cardState(shown, messages)
            open != null || held != null ->
                states.planning(title, messages, reads = open?.reads == true, writing = thread.streaming)
            pending != null -> noticeState(pending, messages)
            messages.isEmpty() -> return
            else -> states.chat(messages)
        }
        show(state.copy(read = thread.read))
    }

    private fun cardState(shown: Card, messages: List<Message>): TaskState {
        if (shown.restored) {
            return states.restored(shown.title, messages, shown.plan, shown.progress, shown.check, shown.presentation)
        }
        if (shown.asking != null) return states.consent(shown.title, messages, shown.plan, shown.presentation)
        val ran = states.of(shown.title, messages, shown.plan, shown.progress, shown.presentation)
        val check = shown.check
        val state = when {
            shown.declined -> states.declined(ran)
            shown.checking != null -> states.checking(ran)
            shown.checkStopped -> states.stoppedCheck(ran)
            check != null -> states.checked(ran, check)
            else -> ran
        }
        if (shown.end == null) return state
        val open = turn
        if (shown.live) {
            return state.copy(acceptsTextReply = held == null && (open == null || open.request.id == shown.request?.id))
        }
        val answering = open != null || held != null
        if (!answering && !shown.closed) return state
        return state.copy(
            result = state.result.takeIf { it is RideResult },
            step = "",
            acceptsTextReply = !answering,
            answering = answering,
        )
    }

    private fun noticeState(pending: Notice, messages: List<Message>): TaskState = when (pending) {
        is Notice.Failed -> states.unplanned(title, messages, Unplanned.NoPlan(pending.cause))
        Notice.Locked -> states.unplanned(title, messages, Unplanned.Locked)
        Notice.Stopped -> states.stoppedPlanning(title, messages)
        Notice.Interrupted -> states.restored(title, messages, null, RunProgress.START, null)
        is Notice.Refused -> states.refused(title, messages, pending.cause)
    }

    private fun show(state: TaskState?, task: Boolean = true) {
        if (state == null) history.clear()
        val next = if (state != null && task) state.copy(taskId = history.current?.id) else state
        if (next == current) return
        current = next
        val targets = listeners.toList()
        main.execute { targets.forEach { if (it in listeners) it.onState(next) } }
    }

    private fun restore(record: TaskRecord?, session: List<AgentMessage>) {
        val messages = ChatThread.of(session).ifEmpty { record?.turns.orEmpty().flatMap { chatTurn(it.text, it.reply) } }
        val last = record?.turns?.lastOrNull()
        if (last == null) {
            thread.reset(messages)
            title = ""
            return render()
        }
        val asked = messages.indexOfLast { it.fromUser && it.text == last.text }
        thread.reset(messages, last.readAt?.takeIf { asked >= 0 }?.let { ReadReceipt(asked, it) })
        title = last.presentation?.title ?: states.requestTitle(record.turns.first().text)
        val plan = last.plan
        when {
            last.state == TurnState.STOPPED -> Unit
            plan != null -> card = Card(title, plan, last.presentation, null, null).apply {
                restored = true
                progress = progressOf(last)
                check = last.check
            }
            last.state != TurnState.DONE -> notice = Notice.Interrupted
        }
        render()
    }

    private fun chatTurn(request: String, reply: String?): List<Message> = buildList {
        add(Message(fromUser = true, text = request))
        reply?.let { add(Message(fromUser = false, text = it)) }
    }

    private fun progressOf(turn: TurnRecord): RunProgress = when (turn.state) {
        TurnState.DONE -> RunProgress(turn.reached, RunOutcome.Done)
        TurnState.STOPPED -> RunProgress(turn.reached, RunOutcome.Stopped)
        TurnState.FAILED -> RunProgress(
            turn.reached, RunOutcome.Failed(turn.reached, turn.failure ?: FailureReason.RUNNER_FAILED),
        )
        TurnState.DISPATCHED, TurnState.PLANNED, TurnState.RUNNING ->
            RunProgress(turn.reached, null)
    }

    /** [reports] is true when the request has its answer and Alamos now reports the end of its task. */
    private class OpenTurn(val request: UserRequest, val reports: Boolean = false) {
        var reads = false
    }

    /** A message that the loop did not take yet. It goes again when the open turn ends, and Stop stops it too. */
    private class Held(val request: UserRequest) {
        var stopped = false
    }

    private inner class Card(
        val title: String,
        val plan: Plan,
        val presentation: TaskPresentation?,
        val request: UserRequest?,
        val end: ((TaskEnd) -> Unit)?,
    ) {
        var progress: RunProgress = RunProgress.START
        var check: CheckResult? = null
        var checking: Checking? = null
        var checkStopped = false
        var stopping = false
        var reported = false
        var closed = false
        var restored = false
        var asking: Ask? = null
        var declined = false

        val live: Boolean get() = end != null && !reported
    }

    private class Ask(val runId: String, val started: () -> Unit)

    private sealed interface Notice {
        data class Failed(val cause: String) : Notice

        data object Locked : Notice

        data object Stopped : Notice

        data object Interrupted : Notice

        data class Refused(val cause: RunText) : Notice
    }

    private companion object {
        const val RUN_ID_SEPARATOR = "/"
    }
}
