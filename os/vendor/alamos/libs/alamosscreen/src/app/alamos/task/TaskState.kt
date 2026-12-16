package app.alamos.task

import app.alamos.ui.tokens.AssistantColors

enum class TaskStatus { PROPOSED, RUNNING, DONE, INCOMPLETE, STOPPED, INTERRUPTED }

enum class WebKind { SEARCH, PAGE }

enum class WebState { RUNNING, DONE, FAILED, STOPPED }

data class WebLink(val title: String, val url: String)

data class WebActivity(val kind: WebKind, val state: WebState, val detail: String = "", val links: List<WebLink> = emptyList())

enum class ActivityKind {
    APPS_FIND, DEFAULT_APPS, NOTIFICATIONS, FOREGROUND_APP, LOCATION, WIFI_LIST, ACCOUNTS, TASK_START, TASK_STOP, WAITING, OTHER,
}

enum class ActivityState { RUNNING, DONE, NOT_CONFIRMED, FAILED, STOPPED }

data class AppOption(val label: String, val packageName: String)

data class ToolActivity(
    val id: String,
    val name: String,
    val web: WebActivity? = null,
    val kind: ActivityKind = ActivityKind.OTHER,
    val state: ActivityState = ActivityState.RUNNING,
    val detail: String = "",
    val agent: String = "",
    val candidates: List<AppOption> = emptyList(),
)

data class WorkSpan(val startedAt: Long, val endedAt: Long? = null)

data class Message(
    val fromUser: Boolean,
    val text: String,
    val tools: List<ToolActivity> = emptyList(),
    val key: String = "",
    val work: WorkSpan? = null,
)

data class ReadReceipt(val message: Int, val at: Long)

data class Step(val app: String, val text: String)

/** One observed execution step. The image is an encoded screenshot of that step, if available. */
data class StepSnapshot(val number: Int, val title: String, val status: String, val image: ByteArray?, val outcome: TaskStatus = TaskStatus.DONE)

/** The active action and the last finished step on one executor screen. */
data class ScreenProgress(val app: String, val active: String?, val last: StepSnapshot?)

enum class StepMark { DONE, CURRENT, WAITING, ENDED, FAILED }

data class StepCount(val number: Int, val total: Int)

data class Action(val id: String, val label: String, val primary: Boolean = false)

data class Place(val name: String, val detail: String)

sealed interface TaskResult

data class SummaryResult(val text: String) : TaskResult

data class RideResult(
    val app: String,
    val note: String,
    val sign: String,
    val value: String,
    val from: Place,
    val to: Place,
) : TaskResult

data class TaskState(
    val title: String,
    val status: TaskStatus,
    val thread: List<Message>,
    val step: String,
    val steps: List<Step> = emptyList(),
    val reached: Int = 0,
    val actions: List<Action> = emptyList(),
    val result: TaskResult? = null,
    val acceptsTextReply: Boolean = false,
    /** The task that a text reply must name. Null when the state is not a task. */
    val taskId: String? = null,
    val snapshots: List<StepSnapshot> = emptyList(),
    val screens: List<ScreenProgress> = emptyList(),
    val observedSteps: Map<Int, StepMark> = emptyMap(),
    val showTaskCard: Boolean = true,
    val read: ReadReceipt? = null,
    val onMainScreen: Boolean = false,
    val worksOnScreen: Boolean = true,
    /** The task ended and Alamos still writes its answer. */
    val answering: Boolean = false,
)

val TaskState.headsScreen: Boolean
    get() = showTaskCard && (thread.isEmpty() || status == TaskStatus.PROPOSED || status == TaskStatus.RUNNING && worksOnScreen)

val TaskState.cardNote: String?
    get() = step.takeIf { status == TaskStatus.PROPOSED && it.isNotBlank() }

val TaskState.cardActions: List<Action>
    get() = if (result is RideResult) emptyList() else actions

fun markOf(index: Int, reached: Int, status: TaskStatus): StepMark = when {
    index < reached || status == TaskStatus.DONE -> StepMark.DONE
    index == reached && status == TaskStatus.INCOMPLETE -> StepMark.FAILED
    index == reached && (status == TaskStatus.STOPPED || status == TaskStatus.INTERRUPTED) -> StepMark.ENDED
    index == reached -> StepMark.CURRENT
    else -> StepMark.WAITING
}

fun stepTextOf(state: TaskState): String =
    state.step.ifEmpty { (state.result as? SummaryResult)?.text.orEmpty() }

/** Present the executor's result as a reply. Keep the written check result verbatim. */
fun replyOf(state: TaskState): String? {
    if (state.status.open || state.status == TaskStatus.PROPOSED || state.result is RideResult) return null
    val reply = (state.result as? SummaryResult)?.text ?: state.step
    val last = state.thread.lastOrNull()
    return reply.takeIf { it.isNotBlank() && !(last?.fromUser == false && (last.text == it || last.text.endsWith("\n$it"))) }
}

fun countOf(state: TaskState): StepCount? {
    if (!state.status.open || state.step.isEmpty() || state.reached !in state.steps.indices) return null
    return StepCount(state.reached + 1, state.steps.size)
}

val TaskStatus.dot: Int
    get() = when (this) {
        TaskStatus.RUNNING, TaskStatus.DONE, TaskStatus.INCOMPLETE -> AssistantColors.INK
        TaskStatus.PROPOSED, TaskStatus.STOPPED, TaskStatus.INTERRUPTED -> AssistantColors.SECONDARY
    }

val TaskStatus.open: Boolean
    get() = this == TaskStatus.RUNNING

/** The user can stop the task or the answer, and Alamos takes no new request until then. */
val TaskState.stops: Boolean
    get() = status.open || answering
