package app.alamos.bar.link

import app.alamos.bar.BarMode
import app.alamos.bar.BarTask
import app.alamos.bar.BarTaskStatus

object BarWire {
    const val NO_TASK = -1
    private const val RUNNING = 0
    private const val DONE = 2

    private val modes = listOf(BarMode.IDLE, BarMode.CAPTURE, BarMode.PROCESSING, BarMode.NOTHING_HEARD)
    private val statuses = mapOf(RUNNING to BarTaskStatus.RUNNING, DONE to BarTaskStatus.DONE)

    fun code(mode: BarMode): Int = modes.indexOf(mode)

    fun mode(code: Int): BarMode = modes.getOrNull(code) ?: BarMode.IDLE

    fun status(task: BarTask?): Int = statuses.entries.firstOrNull { it.value == task?.status }?.key ?: NO_TASK

    fun task(status: Int, done: Int, total: Int, label: String?): BarTask? =
        statuses[status]?.let { BarTask(it, done, total, label.orEmpty()) }
}
