package app.alamos.agent.domain.agent

import app.alamos.agent.domain.command.Browse
import app.alamos.agent.domain.command.StepClass
import app.alamos.agent.domain.command.Plan
import app.alamos.agent.domain.command.Screen
import app.alamos.agent.domain.command.ScreenBlock
import app.alamos.agent.domain.command.PlanCheck
import app.alamos.agent.domain.command.PlanCheckResult
import app.alamos.agent.domain.command.Step
import app.alamos.agent.domain.command.VisualRole
import app.alamos.agent.domain.executor.FailureReason
import app.alamos.agent.domain.executor.Preview
import app.alamos.agent.domain.executor.RunOutcome
import app.alamos.agent.domain.executor.RunWire
import app.alamos.agent.domain.function.FunctionList
import app.alamos.agent.domain.function.FunctionOutcome
import app.alamos.agent.domain.function.PublishedFunction
import app.alamos.agent.domain.json.JsonError
import app.alamos.agent.domain.json.JsonText
import app.alamos.agent.domain.orchestrator.CheckResult
import app.alamos.agent.domain.orchestrator.CloudPlanWire
import app.alamos.agent.domain.orchestrator.TaskPresentation
import app.alamos.agent.domain.orchestrator.UserRequest
import app.alamos.agent.domain.planner.read.AppResolver
import app.alamos.agent.domain.planner.read.DefaultApps
import app.alamos.agent.domain.planner.read.LockScreen
import app.alamos.agent.domain.planner.read.Planning
import app.alamos.agent.domain.planner.read.ReadCall
import app.alamos.agent.domain.planner.read.ReadToolText
import app.alamos.agent.domain.planner.read.ReadTools
import app.alamos.agent.domain.snapshot.state.InstalledApp
import java.util.concurrent.Executor
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.atomic.AtomicBoolean

internal data class ToolTurn(val request: UserRequest, val session: List<AgentMessage>, val visual: String?)

internal sealed interface ToolProgress {
    data object Started : ToolProgress

    data class Done(val content: String) : ToolProgress
}

internal fun interface AgentTools {
    fun call(call: ToolCall, turn: ToolTurn, progress: (ToolProgress) -> Unit): Planning

    fun release() {}
}

internal data class AgentTask(val request: UserRequest, val plan: Plan, val presentation: TaskPresentation, val callId: String)

internal sealed interface TaskEnd {
    data class Ran(
        val outcome: RunOutcome,
        val check: CheckResult?,
        val screen: Screen? = null,
        val calls: Map<Int, FunctionOutcome> = emptyMap(),
        val preview: Preview? = null,
    ) : TaskEnd

    data class Refused(val reason: String) : TaskEnd

    data object Declined : TaskEnd
}

internal interface TaskPort {
    fun start(task: AgentTask, started: () -> Unit, ended: (TaskEnd) -> Unit): Planning?

    fun stop(): Boolean
}

/** The planner can name a control only with a label that a result showed, so a run that was read gives its last screen. */
internal fun ToolResults.ended(end: TaskEnd): String = when (end) {
    is TaskEnd.Refused -> task(TaskResultStatus.REJECTED, reason = end.reason)
    TaskEnd.Declined -> task(TaskResultStatus.CONSENT_DECLINED)
    is TaskEnd.Ran -> when (val outcome = end.outcome) {
        RunOutcome.Done -> end.preview?.let { previewed(it, end.calls) } ?: when (val check = end.check) {
            null -> task(TaskResultStatus.CONFIRMED, calls = end.calls)
            is CheckResult.Confirmed -> task(TaskResultStatus.CONFIRMED, evidence = check.summary, screen = end.lastScreen, calls = end.calls)
            is CheckResult.NotConfirmed -> task(TaskResultStatus.NOT_CONFIRMED, evidence = check.summary, screen = end.lastScreen, calls = end.calls)
            is CheckResult.Unchecked -> task(TaskResultStatus.NOT_CONFIRMED, reason = check.cause, screen = end.lastScreen, calls = end.calls)
            CheckResult.Locked -> task(TaskResultStatus.NOT_CONFIRMED, reason = ToolText.LOCKED, calls = end.calls)
        }
        RunOutcome.Stopped -> task(TaskResultStatus.STOPPED, calls = end.calls)
        is RunOutcome.Failed ->
            if (outcome.reason == FailureReason.NOT_ALLOWED) task(TaskResultStatus.CONSENT_DECLINED, step = outcome.index + 1, calls = end.calls)
            else task(
                TaskResultStatus.FAILED,
                step = outcome.index + 1,
                reason = RunWire.reason(outcome.reason),
                evidence = when (val check = end.check) {
                    is CheckResult.Confirmed -> check.summary
                    is CheckResult.NotConfirmed -> check.summary
                    is CheckResult.Unchecked, CheckResult.Locked, null -> null
                },
                screen = end.lastScreen,
                escalation = outcome.escalation,
                calls = end.calls,
            )
    }
}

private val TaskEnd.Ran.lastScreen: String? get() = screen?.let { ScreenBlock.of(it).text }

internal class DeviceAgentTools(
    private val reads: ReadTools,
    private val apps: () -> List<InstalledApp>,
    private val isLaunchable: (String) -> Boolean,
    private val lockScreen: LockScreen,
    private val tasks: TaskPort,
    private val readers: Executor,
    private val taskThread: Executor,
    private val allowCloudVision: () -> Boolean,
    private val allowAll: () -> Boolean,
    private val browser: PageBrowser,
    private val defaults: () -> DefaultApps? = { null },
    private val functions: () -> List<PublishedFunction> = { emptyList() },
) : AgentTools {
    override fun release() = browser.release()

    override fun call(call: ToolCall, turn: ToolTurn, progress: (ToolProgress) -> Unit): Planning = when (call.name) {
        ToolName.START_TASK -> startTask(call, turn, progress)
        ToolName.STOP_TASK -> {
            taskThread.execute { progress(ToolProgress.Done(ToolResults.stop(tasks.stop()))) }
            Planning {}
        }
        ToolName.BROWSER_OPEN -> page(call, progress) { arguments, done ->
            val url = (arguments[ToolField.URL] as? String)?.trim()
            if (url == null || !WebAddress.opens(url)) null else browser.open(url, done)
        }
        ToolName.BROWSER_FOLLOW -> page(call, progress) { arguments, done ->
            val link = (arguments[ToolField.LINK] as? Number)?.toInt()
            if (link == null || link !in 1..PageText.MAX_LINKS) null else browser.follow(link, done)
        }
        ReadToolText.RESOLVE_APPS -> read(call, progress) { arguments ->
            val resolver = AppResolver(apps, userText(turn.session), defaults, allowAll())
            val result = ReadTools(listOf(resolver.tool)).plain(ReadCall(call.id, call.name, arguments))
            if (result.failed) ToolResults.read(false, result.text) else ToolResults.resolved(result.text, resolver.exactMatches(), resolver.candidates())
        }
        else -> read(call, progress) { arguments ->
            if (call.name == ReadToolText.READ_NOTIFICATION_TEXT && lockScreen.shows()) {
                return@read ToolResults.read(false, ToolText.LOCKED)
            }
            val result = reads.plain(ReadCall(call.id, call.name, arguments))
            ToolResults.read(!result.failed, result.text)
        }
    }

    private fun page(
        call: ToolCall,
        progress: (ToolProgress) -> Unit,
        load: (Map<String, Any?>, (PageRead) -> Unit) -> Planning?,
    ): Planning {
        val arguments = arguments(call) ?: run {
            progress(ToolProgress.Done(ToolResults.read(false, ToolText.BAD_ARGUMENTS)))
            return Planning {}
        }
        val handle = load(arguments) { read -> progress(ToolProgress.Done(ToolResults.page(read))) }
        if (handle == null) progress(ToolProgress.Done(ToolResults.read(false, PageText.NOT_ALLOWED)))
        return handle ?: Planning {}
    }

    private fun read(call: ToolCall, progress: (ToolProgress) -> Unit, run: (Map<String, Any?>) -> String): Planning {
        val arguments = arguments(call) ?: run {
            progress(ToolProgress.Done(ToolResults.read(false, ToolText.BAD_ARGUMENTS)))
            return Planning {}
        }
        val cancelled = AtomicBoolean()
        try {
            readers.execute {
                val content = try {
                    run(arguments)
                } catch (_: RuntimeException) {
                    ToolResults.read(false, ToolText.READ_FAILED)
                }
                if (!cancelled.get()) progress(ToolProgress.Done(content))
            }
        } catch (_: RejectedExecutionException) {
            progress(ToolProgress.Done(ToolResults.read(false, ToolText.READ_FAILED)))
        }
        return Planning { cancelled.set(true) }
    }

    private fun startTask(call: ToolCall, turn: ToolTurn, progress: (ToolProgress) -> Unit): Planning {
        val outcome = try {
            check(call, turn)
        } catch (_: RuntimeException) {
            Checked.Rejected(ToolText.CHECK_FAILED)
        }
        val task = when (val checked = outcome) {
            is Checked.Rejected -> {
                progress(ToolProgress.Done(ToolResults.task(TaskResultStatus.REJECTED, reason = checked.reason)))
                return Planning {}
            }
            is Checked.Ready -> checked.task
        }
        var run: Planning? = null
        taskThread.execute {
            run = tasks.start(
                task,
                started = { progress(ToolProgress.Started) },
                ended = { end -> progress(ToolProgress.Done(ToolResults.ended(end))) },
            )
            if (run == null) progress(ToolProgress.Done(ToolResults.task(TaskResultStatus.REJECTED, reason = ToolText.TASK_OPEN)))
        }
        return Planning { taskThread.execute { run?.cancel() } }
    }

    private fun check(call: ToolCall, turn: ToolTurn): Checked {
        val arguments = arguments(call) ?: return Checked.Rejected(ToolText.BAD_ARGUMENTS)
        val presentation = TaskPresentation.read(
            mapOf(ToolField.TITLE to arguments[ToolField.TITLE], ToolField.DESCRIPTION to arguments[ToolField.DESCRIPTION]),
        ) ?: return Checked.Rejected(ToolText.BAD_PRESENTATION)
        val raw = arguments[ToolField.PLAN] as? Map<*, *> ?: return Checked.Rejected(ToolText.NO_PLAN)
        val graph = CloudPlanWire.decode(raw) ?: return Checked.Rejected(ToolText.BAD_PLAN_VERSION)
        if (lockScreen.shows()) return Checked.Rejected(ToolText.LOCKED)
        val allowed = resolvedPackages(turn.session)
        val launchable = { allowed.filterTo(mutableSetOf(), isLaunchable) }
        val plan = when (val checked = PlanCheck(launchable, ORDER_OR_PAY_CHECKED_AT_RUN).check(graph, functions = FunctionList.offered(functions()))) {
            is PlanCheckResult.Invalid -> return Checked.Rejected(checked.errors.joinToString(ToolText.ERROR_SEPARATOR))
            is PlanCheckResult.Valid -> checked.plan
        }
        val first = plan.steps.firstOrNull()
        if (first !is Step.Open && first !is Step.Call) return Checked.Rejected(ToolText.FIRST_STEP_OPEN)
        val visual = turn.visual?.let { wire -> VisualRole.entries.firstOrNull { it.wire == wire } }
            ?.let { if (allowCloudVision()) it else VisualRole.DEVICE }
        val evidence = NotificationEvidence.bind(plan.graph.nodes.map { it.purpose }, turn.session)
            ?: return Checked.Rejected("Read the referenced notification in this turn before starting the task.")
        val browse = when (arguments["browse"]) {
            null -> null
            "compare" -> Browse.COMPARE
            "inspect" -> Browse.INSPECT
            else -> return Checked.Rejected(ToolText.BAD_ARGUMENTS)
        }
        if (browse != null && (plan.screens.size != 1 || plan.steps.count { it is Step.Open } != 1 ||
                plan.steps.any { it.stepClass == StepClass.IRREVERSIBLE ||
                    it !is Step.Open && it !is Step.Reach && it !is Step.Scroll && it !is Step.Tap && it !is Step.Type })) {
            return Checked.Rejected("Use one app and navigation steps only for browsing.")
        }
        return Checked.Ready(AgentTask(turn.request, plan.copy(browse = browse, visual = visual, notificationEvidence = evidence), presentation, call.id))
    }

    private fun arguments(call: ToolCall): Map<String, Any?>? {
        val raw = try {
            JsonText.read(call.arguments)
        } catch (_: JsonError) {
            return null
        } as? Map<*, *> ?: return null
        return raw.entries.associate { (key, value) -> (key as? String ?: return null) to value }
    }

    private fun userText(session: List<AgentMessage>): String =
        session.filterIsInstance<AgentMessage.User>().joinToString(USER_TEXT_SEPARATOR) { it.content }

    private fun resolvedPackages(session: List<AgentMessage>): Set<String> {
        val names = session.filterIsInstance<AgentMessage.Assistant>().flatMap { it.toolCalls }.associate { it.id to it.name }
        return session.filterIsInstance<AgentMessage.Tool>()
            .filter { names[it.toolCallId] == ReadToolText.RESOLVE_APPS }
            .flatMapTo(mutableSetOf()) { ToolResults.resolvedPackages(it.content) }
    }

    private sealed interface Checked {
        data class Ready(val task: AgentTask) : Checked

        data class Rejected(val reason: String) : Checked
    }

    private companion object {
        const val USER_TEXT_SEPARATOR = "\n"
        val ORDER_OR_PAY_CHECKED_AT_RUN: () -> Boolean = { true }
    }
}
