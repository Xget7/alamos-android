package app.alamos.agent.ui.task

import app.alamos.agent.domain.command.Cause
import app.alamos.agent.domain.command.Goal
import app.alamos.agent.domain.command.DeviceKey
import app.alamos.agent.domain.command.MatchSide
import app.alamos.agent.domain.command.Motion
import app.alamos.agent.domain.command.PackageName
import app.alamos.agent.domain.command.Plan
import app.alamos.agent.domain.command.Step
import app.alamos.agent.domain.command.StepClass
import app.alamos.agent.domain.command.WrittenGoal
import app.alamos.agent.domain.executor.Escalation
import app.alamos.agent.domain.executor.EscalationKind
import app.alamos.agent.domain.executor.FailureReason
import app.alamos.agent.domain.executor.ReadNavigation
import app.alamos.agent.domain.executor.MatchCount
import app.alamos.agent.domain.executor.RunOutcome
import app.alamos.agent.domain.executor.StepResult
import app.alamos.agent.domain.function.FunctionOutcome
import app.alamos.task.ScreenProgress
import app.alamos.task.StepMark
import app.alamos.task.StepSnapshot
import app.alamos.agent.domain.executor.RunProgress
import app.alamos.agent.domain.executor.StepRepair
import app.alamos.agent.domain.orchestrator.CheckResult
import app.alamos.agent.domain.orchestrator.TaskPresentation
import app.alamos.task.Action
import app.alamos.task.Message
import app.alamos.task.Step as TaskStep
import app.alamos.task.SummaryResult
import app.alamos.task.TaskState
import app.alamos.task.TaskStatus

internal fun interface AppLabels {
    fun label(app: PackageName): String
}

internal sealed interface Unplanned {
    data class NoPlan(val text: String) : Unplanned

    data object Locked : Unplanned
}

internal fun interface RunStrings {
    operator fun invoke(text: RunText, vararg args: String): String
}

internal class RunTaskState(private val strings: RunStrings, private val labels: AppLabels) {
    fun of(
        title: String, thread: List<Message>, plan: Plan, progress: RunProgress, presentation: TaskPresentation? = null,
    ): TaskState {
        val texts = plan.steps.map(::text)
        fun activity(index: Int): String {
            if (index !in progress.screenActions) return texts.getOrElse(index) { "" }
            val action = when (progress.screenActions[index]) {
                ReadNavigation.BACK -> RunText.EXECUTOR_BACK
                ReadNavigation.FORWARD -> RunText.EXECUTOR_FORWARD
                ReadNavigation.BACKWARD -> RunText.EXECUTOR_BACKWARD
                ReadNavigation.READ -> RunText.EXECUTOR_READ
                ReadNavigation.CONTINUE -> RunText.EXECUTOR_CONTINUE
                StepRepair.SUPERVISION -> RunText.SUPERVISING
                StepRepair.ACTIVITY -> RunText.EXECUTOR_REPAIRING
                StepRepair.REACH_ACTIVITY -> RunText.EXECUTOR_REACHING
                StepRepair.PREVIEW_ACTIVITY -> RunText.EXECUTOR_LOOKING
                else -> RunText.EXECUTOR_CHOOSING
            }
            return strings(action, appOf(plan, index))
        }
        val results = progress.stepFrames.map { frame ->
            val status = when (val result = frame.result) {
                StepResult.Done -> strings(RunText.STEP_DONE)
                StepResult.DoneLate -> strings(RunText.STEP_DONE_LATE)
                StepResult.Skipped -> strings(RunText.STEP_SKIPPED)
                StepResult.Reconciled -> strings(RunText.STEP_RECONCILED)
                StepResult.Stopped -> strings(RunText.STEP_STOPPED)
                is StepResult.Failed -> cause(result.reason)
            }
            val outcome = when (frame.result) {
                is StepResult.Failed -> TaskStatus.INCOMPLETE
                StepResult.Stopped, StepResult.Skipped -> TaskStatus.STOPPED
                StepResult.Done, StepResult.DoneLate, StepResult.Reconciled -> TaskStatus.DONE
            }
            StepSnapshot(frame.number, texts[frame.index], status, frame.jpeg, outcome)
        }
        val snapshots = buildList {
            progress.stepFrames.forEachIndexed { i, frame ->
                if (frame.selected) {
                    add(StepSnapshot(size, texts[frame.index], strings(RunText.TAP_TARGET), frame.target, TaskStatus.RUNNING))
                }
                add(results[i].copy(number = size))
            }
        }
        return TaskState(
            title = title,
            status = status(progress.outcome),
            thread = thread,
            step = if (progress.outcome == null && progress.reached in progress.screenActions) activity(progress.reached) else step(plan, texts, progress),
            steps = texts.mapIndexed { index, text -> TaskStep(appOf(plan, index), text) },
            snapshots = snapshots,
            screens = plan.screens.takeIf { it.size > 1 }.orEmpty().map { lane ->
                fun belongs(index: Int) = plan.graph.nodes[index].screen == lane
                val active = progress.active.firstOrNull(::belongs)
                val last = progress.stepFrames.indexOfLast { belongs(it.index) }
                val index = active ?: progress.stepFrames.getOrNull(last)?.index
                    ?: plan.graph.nodes.indexOfFirst { it.screen == lane }
                ScreenProgress(
                    appOf(plan, index).ifEmpty { lane.name },
                    active?.let(::activity).takeIf { progress.outcome == null },
                    results.getOrNull(last),
                )
            },
            observedSteps = if (plan.screens.size > 1) buildMap {
                progress.stepFrames.forEach { frame ->
                    put(frame.index, when (frame.result) {
                        StepResult.Done, StepResult.DoneLate, StepResult.Reconciled -> StepMark.DONE
                        is StepResult.Failed -> StepMark.FAILED
                        StepResult.Skipped, StepResult.Stopped -> StepMark.ENDED
                    })
                }
                if (progress.outcome == null) progress.active.forEach { put(it, StepMark.CURRENT) }
            } else emptyMap(),
            reached = progress.reached,
            result = summary(plan, progress),
            // An ended task accepts a reply that continues it. A running task does not.
            acceptsTextReply = progress.outcome != null,
            onMainScreen = progress.shown || showsApp(plan, progress),
            worksOnScreen = plan.screens.isNotEmpty(),
        )
    }

    private fun showsApp(plan: Plan, progress: RunProgress) = plan.steps.withIndex().any { (index, step) ->
        step is Step.Call && step.shows && progress.calls[index] is FunctionOutcome.Returned
    }

    fun consent(title: String, thread: List<Message>, plan: Plan, presentation: TaskPresentation?): TaskState {
        val named = plan.steps.filter { it.stepClass == StepClass.IRREVERSIBLE }.map(::text)
            .reduce { list, next -> strings(RunText.STEP_PAIR, list, next) }
        return of(title, thread, plan, RunProgress.START, presentation).copy(
            status = TaskStatus.PROPOSED,
            step = strings(RunText.CONSENT_STEP, named),
            observedSteps = emptyMap(),
            actions = listOf(
                Action(ACCEPT, strings(RunText.ACCEPT), primary = true),
                Action(DECLINE, strings(RunText.DECLINE)),
            ),
            acceptsTextReply = false,
        )
    }

    fun declined(state: TaskState) = state.copy(
        status = TaskStatus.STOPPED, step = strings(RunText.CONSENT_DECLINED), actions = emptyList(), result = null,
        acceptsTextReply = true,
    )

    fun recoveryTitle() = strings(RunText.TASK)

    fun requestTitle(request: String): String = shortTitle(request.trim().substringBefore('\n').substringBefore(". "))

    fun planTitle(title: String, plan: Plan): String =
        when (val goal = settingChange(plan)) {
            is WrittenGoal.On -> shortTitle(strings(RunText.TURN_ON, goal.label.text.removePrefix(SETTING_LABEL_PREFIX)))
            is WrittenGoal.Off -> shortTitle(strings(RunText.TURN_OFF, goal.label.text.removePrefix(SETTING_LABEL_PREFIX)))
            else -> title
        }

    fun planning(title: String, thread: List<Message>, reads: Boolean = false, writing: Boolean = false) =
        TaskState(
            title, TaskStatus.RUNNING, thread,
            if (writing) "" else strings(if (reads) RunText.PLANNING_READS else RunText.PLANNING),
            showTaskCard = false,
        )

    fun checkStopped() = strings(RunText.CHECK_STOPPED)

    fun chat(thread: List<Message>) =
        TaskState("", TaskStatus.DONE, thread, "", acceptsTextReply = true, showTaskCard = false)

    fun unplanned(title: String, thread: List<Message>, cause: Unplanned) =
        TaskState(title, TaskStatus.INCOMPLETE, thread, text(cause), acceptsTextReply = true, showTaskCard = false)

    /** A request that did not reach the network. The state names no task, so no reply can continue one. */
    fun refused(title: String, thread: List<Message>, cause: RunText) =
        TaskState(title, TaskStatus.STOPPED, thread, strings(cause), showTaskCard = false)

    fun stoppedPlanning(title: String, thread: List<Message>) = TaskState(
        title, TaskStatus.STOPPED, thread, "",
        result = SummaryResult(strings(RunText.TURN_STOPPED)),
        showTaskCard = false,
        acceptsTextReply = true,
    )

    fun checking(state: TaskState) = state.copy(
        status = TaskStatus.RUNNING, step = strings(RunText.CHECKING), result = null, acceptsTextReply = false,
    )

    fun stoppedCheck(state: TaskState) =
        state.copy(status = TaskStatus.STOPPED, step = strings(RunText.CHECK_STOPPED), acceptsTextReply = true)

    fun checked(state: TaskState, result: CheckResult): TaskState = when (result) {
        is CheckResult.Confirmed -> state.copy(result = SummaryResult(result.summary), acceptsTextReply = true)
        is CheckResult.NotConfirmed -> state.copy(
            status = TaskStatus.INCOMPLETE, step = result.summary, result = null, acceptsTextReply = true,
        )
        is CheckResult.Unchecked -> state.copy(
            status = TaskStatus.INCOMPLETE, step = result.cause, result = null, acceptsTextReply = true,
        )
        CheckResult.Locked -> state.copy(
            status = TaskStatus.INCOMPLETE, step = strings(RunText.CHECK_LOCKED), result = null, acceptsTextReply = true,
        )
    }

    /**
     * The task that a previous process left. A run that did not end shows as interrupted,
     * so the user can ask again and the next request carries the task ID.
     */
    fun restored(
        title: String, thread: List<Message>, plan: Plan?, progress: RunProgress, check: CheckResult?,
        presentation: TaskPresentation? = null,
    ): TaskState {
        if (plan == null) {
            return TaskState(
                title, TaskStatus.INCOMPLETE, thread, strings(RunText.REPLY_INTERRUPTED),
                acceptsTextReply = true, showTaskCard = false,
            )
        }
        val base = of(title, thread, plan, progress, presentation)
        val state = check?.let { checked(base, it) } ?: base
        return if (progress.outcome == null) {
            state.copy(
                status = TaskStatus.INTERRUPTED, step = strings(RunText.INTERRUPTED), result = null,
                acceptsTextReply = true,
            )
        } else {
            state
        }
    }

    private fun text(cause: Unplanned) = when (cause) {
        is Unplanned.NoPlan -> cause.text
        Unplanned.Locked -> strings(RunText.PLANNING_LOCKED)
    }

    private fun settingChange(plan: Plan): Goal? {
        if (plan.usedApps.size != 1) return null
        return plan.steps.filter { it.stepClass != StepClass.READ }.singleOrNull()
            ?.takeIf { it.stepClass == StepClass.REVERSIBLE }?.goal
    }

    private fun shortTitle(text: String): String {
        val title = text.trimEnd('.', '!', '?', ' ').ifBlank { strings(RunText.TASK) }
        if (title.length <= MAX_TITLE) return title
        val prefix = title.take(MAX_TITLE - 1).trimEnd().dropLastWhile { it.isHighSurrogate() }
        return prefix.substringBeforeLast(' ', prefix) + "…"
    }

    private fun appOf(plan: Plan, index: Int) =
        ((plan.steps[index] as? Step.Call)?.app ?: plan.laneApp(index))?.let(labels::label) ?: ""

    private fun status(outcome: RunOutcome?) = when (outcome) {
        null -> TaskStatus.RUNNING
        RunOutcome.Done -> TaskStatus.DONE
        RunOutcome.Stopped -> TaskStatus.STOPPED
        is RunOutcome.Failed -> TaskStatus.INCOMPLETE
    }

    private fun step(plan: Plan, texts: List<String>, progress: RunProgress) = when (val outcome = progress.outcome) {
        null -> texts.getOrElse(progress.reached) { "" }
        is RunOutcome.Failed -> failure(plan, outcome)
        RunOutcome.Done, RunOutcome.Stopped -> ""
    }

    private fun summary(plan: Plan, progress: RunProgress) = when (progress.outcome) {
        RunOutcome.Done -> SummaryResult(progress.matches?.let(::matchSummary) ?: summaryText(plan, progress.reached))
        RunOutcome.Stopped -> SummaryResult(summaryText(plan, progress.reached))
        null, is RunOutcome.Failed -> null
    }

    private fun summaryText(plan: Plan, reached: Int) =
        plan.steps.getOrNull(reached - 1)?.let(::sentence) ?: strings(RunText.NOTHING_CONFIRMED)

    private fun matchSummary(count: MatchCount) =
        strings(RunText.MATCH_SUMMARY, count.matched.toString(), count.rows.toString(), count.pending.toString())

    private fun sentence(step: Step): String = when (val goal = step.goal) {
        is WrittenGoal.App -> strings(RunText.IS_OPEN, labels.label(goal.app))
        is WrittenGoal.On -> strings(RunText.IS_ON, goal.label.text)
        is WrittenGoal.Off -> strings(RunText.IS_OFF, goal.label.text)
        is WrittenGoal.Shown -> strings(RunText.ON_SCREEN, goal.label.text)
        is WrittenGoal.Gone -> strings(RunText.NO_LONGER_ON_SCREEN, goal.label.text)
        is WrittenGoal.Selected -> strings(RunText.IS_SELECTED, goal.label.text)
        is Goal.Level -> strings(RunText.SHOWS_LEVEL, (step as? Step.Targeted)?.at?.label ?: strings(RunText.UNNAMED_CONTROL), goal.level.toString())
        Goal.ValueRead -> if (step is Step.ReadValue) {
            strings(RunText.VALUE_READ, step.at.label ?: strings(RunText.UNNAMED_CONTROL))
        } else {
            strings(RunText.CODE_RECEIVED)
        }
        Goal.ListRead -> strings(RunText.LIST_READ)
        Goal.Returned -> strings(RunText.FUNCTION_RETURNED, labels.label((step as Step.Call).app))
        Goal.OnMainScreen -> strings(RunText.ON_MAIN_SCREEN)
        Goal.Previewed -> strings(RunText.PREVIEWED)
        is Goal.Holds, Goal.HoldsValue -> strings(RunText.HAS_NEW_TEXT, (step as? Step.Targeted)?.at?.label ?: strings(RunText.THE_FIELD))
    }

    private fun text(step: Step) = when (step) {
        is Step.Open -> strings(RunText.OPEN, labels.label(step.app))
        is Step.Tap -> strings(RunText.SELECT, step.at.label ?: strings(RunText.UNNAMED_CONTROL))
        is Step.Scroll -> strings(RunText.SCROLL_TO, step.goal.label.text)
        Step.WaitCode -> strings(RunText.WAIT_CODE)
        Step.ReadRows -> strings(RunText.READ_ROWS)
        Step.ReadImages -> strings(RunText.READ_IMAGES)
        Step.Match -> strings(RunText.MATCH)
        Step.EachMatch -> strings(RunText.EACH_MATCH)
        is Step.Call -> strings(RunText.CALL, labels.label(step.app))
        is Step.TapMatch -> strings(if (step.side == MatchSide.ROW) RunText.SELECT_ROW else RunText.SELECT_IMAGE)
        is Step.ReadValue -> strings(RunText.READ_VALUE, step.at.label ?: strings(RunText.UNNAMED_CONTROL))
        is Step.Type, is Step.TypeValue -> (step as Step.Targeted).at.label?.let { strings(RunText.ENTER_TEXT_IN, it) } ?: strings(RunText.ENTER_TEXT)
        is Step.Gesture -> {
            val target = step.at.label ?: strings(RunText.UNNAMED_CONTROL)
            when (val motion = step.motion) {
                Motion.LongPress -> strings(RunText.LONG_PRESS, target)
                Motion.DoubleTap -> strings(RunText.DOUBLE_TAP, target)
                is Motion.Swipe -> strings(RunText.SWIPE, target)
                is Motion.Drag -> strings(RunText.DRAG, target, motion.to.label ?: strings(RunText.UNNAMED_CONTROL))
            }
        }
        is Step.SetLevel -> strings(RunText.SET_LEVEL, step.at.label ?: strings(RunText.UNNAMED_CONTROL), step.level.toString())
        is Step.Press -> strings(if (step.key == DeviceKey.BACK) RunText.PRESS_BACK else RunText.PRESS_ENTER)
        is Step.Reach -> when (val target = step.goal) {
            is WrittenGoal.Shown -> strings(RunText.FIND_LABEL, target.label.text)
            else -> strings(RunText.REACH, sentence(step))
        }
        Step.Show -> strings(RunText.SHOW)
        Step.Peek -> strings(RunText.PEEK)
    }

    private fun failure(plan: Plan, outcome: RunOutcome.Failed): String {
        val target = (plan.steps.getOrNull(outcome.index) as? Step.Reach)?.goal as? WrittenGoal.Shown
        if (target != null && outcome.reason == FailureReason.TIMEOUT &&
            (outcome.escalation == null || outcome.escalation.kind == EscalationKind.FAILED)) {
            val app = appOf(plan, outcome.index)
            if (app.isNotBlank()) return strings(RunText.FIND_TIMEOUT, target.label.text, app)
        }
        val reason = cause(outcome.reason)
        val escalation = outcome.escalation ?: return reason
        if (escalation.kind == EscalationKind.UNAVAILABLE) return strings(RunText.REPAIR_UNAVAILABLE, reason)
        return strings(RunText.REPAIR_TRIED, reason, escalation.tried.size.toString(), stopped(escalation))
    }

    private fun stopped(escalation: Escalation) = when (escalation.cause) {
        Cause.OFF_SCREEN -> strings(RunText.ESCALATED_OFF_SCREEN)
        Cause.AMBIGUOUS -> strings(RunText.ESCALATED_AMBIGUOUS)
        Cause.BLOCKED -> strings(RunText.ESCALATED_BLOCKED)
        Cause.NO_WAY -> strings(RunText.ESCALATED_NO_WAY)
        Cause.UNSAFE -> strings(RunText.ESCALATED_UNSAFE)
        null -> strings(RunText.REPAIR_FAILED)
    }

    private fun cause(reason: FailureReason) = when (reason) {
        FailureReason.NOT_FOUND -> strings(RunText.NOT_FOUND)
        FailureReason.SEVERAL_FOUND -> strings(RunText.SEVERAL_FOUND)
        FailureReason.ACTION_FAILED -> strings(RunText.ACTION_FAILED)
        FailureReason.READ_FAILED -> strings(RunText.READ_FAILED)
        FailureReason.TIMEOUT -> strings(RunText.TIMEOUT)
        FailureReason.APP_LOST -> strings(RunText.APP_LOST)
        FailureReason.NEEDS_CONFIRMATION -> strings(RunText.NEEDS_CONFIRMATION)
        FailureReason.REFUSED -> strings(RunText.REFUSED)
        FailureReason.RUNNER_FAILED -> strings(RunText.RUNNER_FAILED)
        FailureReason.NOT_ALLOWED -> strings(RunText.NOT_ALLOWED)
        FailureReason.DEVICE_LOCKED -> strings(RunText.DEVICE_LOCKED)
        FailureReason.NO_SESSION -> strings(RunText.NO_SESSION)
        FailureReason.SCREEN_LIMIT -> strings(RunText.SCREEN_LIMIT)
        FailureReason.SESSION_CLOSED -> strings(RunText.SESSION_CLOSED)
        FailureReason.EFFECT_UNKNOWN -> strings(RunText.EFFECT_UNKNOWN)
        FailureReason.DELEGATED -> strings(RunText.DELEGATED)
        FailureReason.SIGN_IN_NEEDED -> strings(RunText.SIGN_IN_NEEDED)
        FailureReason.SYSTEM_REQUEST -> strings(RunText.SYSTEM_REQUEST)
    }

    companion object {
        const val ACCEPT = "accept"
        const val DECLINE = "decline"
        const val MAX_TITLE = 48
        const val SETTING_LABEL_PREFIX = "Use "
    }
}

internal enum class RunText {
    EXECUTOR_BACK, EXECUTOR_FORWARD, EXECUTOR_BACKWARD, EXECUTOR_READ, EXECUTOR_CONTINUE, EXECUTOR_REPAIRING, SUPERVISING, TAP_TARGET, EXECUTOR_REACHING, EXECUTOR_LOOKING, EXECUTOR_CHOOSING,
    OPEN,
    SELECT,
    SCROLL_TO,
    WAIT_CODE,
    CODE_RECEIVED,
    READ_VALUE,
    VALUE_READ,
    ENTER_TEXT_IN,
    ENTER_TEXT,
    UNNAMED_CONTROL,
    THE_FIELD,
    IS_OPEN,
    IS_ON,
    IS_OFF,
    ON_SCREEN,
    NO_LONGER_ON_SCREEN,
    HAS_NEW_TEXT,
    READ_ROWS,
    READ_IMAGES,
    MATCH,
    EACH_MATCH,
    SELECT_ROW,
    SELECT_IMAGE,
    LONG_PRESS,
    DOUBLE_TAP,
    SWIPE,
    DRAG,
    SET_LEVEL,
    PRESS_BACK,
    PRESS_ENTER,
    REACH,
    FIND_LABEL,
    FIND_TIMEOUT,
    SHOW,
    ON_MAIN_SCREEN,
    PEEK,
    PREVIEWED,
    IS_SELECTED,
    SHOWS_LEVEL,
    LIST_READ,
    CALL,
    FUNCTION_RETURNED,
    MATCH_SUMMARY,
    NOTHING_CONFIRMED,
    TURN_STOPPED,
    NOT_FOUND,
    SEVERAL_FOUND,
    ACTION_FAILED,
    READ_FAILED,
    TIMEOUT,
    APP_LOST,
    NEEDS_CONFIRMATION,
    REFUSED,
    RUNNER_FAILED,
    NOT_ALLOWED,
    DEVICE_LOCKED,
    NO_SESSION,
    SCREEN_LIMIT,
    SESSION_CLOSED,
    SIGN_IN_NEEDED,
    SYSTEM_REQUEST,
    INTERRUPTED,
    REPLY_INTERRUPTED,
    CONSENT_STEP,
    CONSENT_DECLINED,
    ACCEPT,
    DECLINE,
    STEP_PAIR,
    EFFECT_UNKNOWN,
    DELEGATED,
    REPAIR_TRIED,
    REPAIR_FAILED,
    REPAIR_UNAVAILABLE,
    ESCALATED_OFF_SCREEN,
    ESCALATED_AMBIGUOUS,
    ESCALATED_BLOCKED,
    ESCALATED_NO_WAY,
    ESCALATED_UNSAFE,
    CHECKING,
    CHECK_STOPPED,
    STEP_DONE,
    STEP_DONE_LATE,
    STEP_SKIPPED,
    STEP_RECONCILED,
    STEP_STOPPED,
    CHECK_LOCKED,
    PLANNING,
    PLANNING_READS,
    PLANNING_LOCKED,
    STALE_REPLY,
    HISTORY_UNSAVED,
    TURN_ON,
    TURN_OFF,
    TASK,
}
