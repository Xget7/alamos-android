package app.alamos.agent.ui.task

import app.alamos.task.StepCount
import app.alamos.task.TaskState
import app.alamos.task.TaskStatus
import app.alamos.task.countOf
import app.alamos.task.open
import app.alamos.task.stepTextOf

internal sealed interface NoticeHeader {
    data class Count(val count: StepCount) : NoticeHeader

    data class Status(val status: TaskStatus) : NoticeHeader

    data object Planning : NoticeHeader
    data object Checking : NoticeHeader
}

internal data class NoticeProgress(val done: Int, val total: Int, val indeterminate: Boolean = false)

internal data class TaskNotice(
    val title: String,
    val header: NoticeHeader,
    val text: String,
    val progress: NoticeProgress?,
    val ongoing: Boolean,
) {
    val status: TaskStatus
        get() = when (header) {
            is NoticeHeader.Status -> header.status
            else -> TaskStatus.RUNNING
        }
}

internal sealed interface NoticeChange {
    data object None : NoticeChange

    data object Remove : NoticeChange

    data class Post(val notice: TaskNotice, val replaces: TaskStatus?) : NoticeChange
}

internal fun noticeChange(last: TaskNotice?, next: TaskNotice?): NoticeChange = when {
    next == last -> NoticeChange.None
    next == null -> NoticeChange.Remove
    else -> NoticeChange.Post(next, last?.status?.takeIf { it != next.status })
}

internal fun noticeOf(state: TaskState?): TaskNotice? {
    if (state == null || !state.showTaskCard) return null
    val running = state.status == TaskStatus.RUNNING
    val count = if (running) countOf(state) else null
    val header = when {
        count != null -> NoticeHeader.Count(count)
        running && state.steps.isEmpty() -> NoticeHeader.Planning
        running && state.reached == state.steps.size && state.step.isNotEmpty() -> NoticeHeader.Checking
        else -> NoticeHeader.Status(state.status)
    }
    return TaskNotice(
        title = state.title,
        header = header,
        text = stepTextOf(state),
        progress = if (running) {
            NoticeProgress(state.reached, state.steps.size, header == NoticeHeader.Planning || header == NoticeHeader.Checking)
        } else null,
        ongoing = state.status.open,
    )
}
