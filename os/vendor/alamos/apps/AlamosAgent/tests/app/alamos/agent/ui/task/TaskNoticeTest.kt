package app.alamos.agent.ui.task

import app.alamos.task.Message
import app.alamos.task.Step
import app.alamos.task.StepCount
import app.alamos.task.SummaryResult
import app.alamos.task.TaskState
import app.alamos.task.TaskStatus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TaskNoticeTest {
    private val steps = listOf("Open Settings", "Open Network", "Open Data Saver", "Turn it off", "Check it").map { Step("Settings", it) }

    private fun task(status: TaskStatus, reached: Int, step: String, summary: String? = null) = TaskState(
        title = "Data Saver",
        status = status,
        thread = listOf(Message(fromUser = true, text = "Turn Data Saver off")),
        step = step,
        steps = steps,
        reached = reached,
        result = summary?.let(::SummaryResult),
    )

    @Test
    fun `with no run there is no notification`() {
        assertNull(noticeOf(null))
    }

    @Test
    fun `a running task shows its title, the step count, the current step and the progress, and stays`() {
        val expected = TaskNotice(
            title = "Data Saver",
            header = NoticeHeader.Count(StepCount(2, 5)),
            text = "Open Network",
            progress = NoticeProgress(1, 5),
            ongoing = true,
        )
        assertEquals(expected, noticeOf(task(TaskStatus.RUNNING, 1, "Open Network")))
    }

    @Test
    fun `an ended task shows its status and the summary or the cause, and the user can dismiss it`() {
        assertEquals(
            TaskNotice("Data Saver", NoticeHeader.Status(TaskStatus.DONE), "Use Data Saver is off.", progress = null, ongoing = false),
            noticeOf(task(TaskStatus.DONE, 5, "", summary = "Use Data Saver is off.")),
        )
        assertEquals(
            TaskNotice("Data Saver", NoticeHeader.Status(TaskStatus.INCOMPLETE), "You did not allow Alamos to use the app.", progress = null, ongoing = false),
            noticeOf(task(TaskStatus.INCOMPLETE, 0, "You did not allow Alamos to use the app.")),
        )
        assertEquals(
            TaskNotice("Data Saver", NoticeHeader.Status(TaskStatus.STOPPED), "Open Data Saver is done.", progress = null, ongoing = false),
            noticeOf(task(TaskStatus.STOPPED, 3, "", summary = "Open Data Saver is done.")),
        )
    }

    @Test
    fun `a running task with no step to count shows its status in place of the count`() {
        val notice = noticeOf(task(TaskStatus.RUNNING, 5, ""))
        assertEquals(NoticeHeader.Status(TaskStatus.RUNNING), notice?.header)
    }

    @Test
    fun `planning and checking show progress without a step count`() {
        val planning = noticeOf(task(TaskStatus.RUNNING, 0, "Deciding how to respond").copy(steps = emptyList()))!!
        assertEquals(NoticeHeader.Planning, planning.header)
        assertEquals(NoticeProgress(0, 0, indeterminate = true), planning.progress)

        val checking = noticeOf(task(TaskStatus.RUNNING, 5, "Check the result"))!!
        assertEquals(NoticeHeader.Checking, checking.header)
        assertEquals(NoticeProgress(5, 5, indeterminate = true), checking.progress)
    }

    private val running = noticeOf(task(TaskStatus.RUNNING, 1, "Open Network"))!!
    private val nextStep = noticeOf(task(TaskStatus.RUNNING, 2, "Open Data Saver"))!!
    private val incomplete = noticeOf(task(TaskStatus.INCOMPLETE, 2, "The app needs a sign-in."))!!
    private val done = noticeOf(task(TaskStatus.DONE, 5, "", summary = "Use Data Saver is off."))!!

    @Test
    fun `an equal notice is not posted again`() {
        assertEquals(NoticeChange.None, noticeChange(running, running.copy()))
        assertEquals(NoticeChange.None, noticeChange(null, null))
    }

    @Test
    fun `a new step updates the posted notice of the same status`() {
        assertEquals(NoticeChange.Post(running, replaces = null), noticeChange(null, running))
        assertEquals(NoticeChange.Post(nextStep, replaces = null), noticeChange(running, nextStep))
    }

    @Test
    fun `a new status replaces the old notice`() {
        assertEquals(NoticeChange.Post(incomplete, replaces = TaskStatus.RUNNING), noticeChange(running, incomplete))
        assertEquals(NoticeChange.Post(done, replaces = TaskStatus.RUNNING), noticeChange(running, done))
        assertEquals(NoticeChange.Post(running, replaces = TaskStatus.INCOMPLETE), noticeChange(incomplete, running))
    }

    @Test
    fun `a running notice with no step to count keeps the running status`() {
        val uncounted = noticeOf(task(TaskStatus.RUNNING, 5, ""))!!
        assertEquals(NoticeChange.Post(uncounted, replaces = null), noticeChange(running, uncounted))
    }

    @Test
    fun `when the run goes, the notice goes`() {
        assertEquals(NoticeChange.Remove, noticeChange(done, null))
    }
}
