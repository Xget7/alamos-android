package app.alamos.bar

enum class BarMode { IDLE, CAPTURE, PROCESSING, NOTHING_HEARD }

enum class BarGroup { IDLE, CAPTURE, NOTE }

enum class BarTaskStatus { RUNNING, DONE }

data class BarTask(val status: BarTaskStatus, val done: Int, val total: Int, val label: String = "")

data class BarState(
    val mode: BarMode = BarMode.IDLE,
    val light: Boolean = false,
    val task: BarTask? = null,
    val typing: Boolean = false,
    val alamosInFront: Boolean = false,
    val paused: Boolean = false,
)

val BarMode.group: BarGroup
    get() = when (this) {
        BarMode.IDLE -> BarGroup.IDLE
        BarMode.CAPTURE, BarMode.PROCESSING -> BarGroup.CAPTURE
        BarMode.NOTHING_HEARD -> BarGroup.NOTE
    }

val BarState.shownMode: BarMode
    get() = if (alamosInFront) BarMode.IDLE else mode

val BarState.voiceSelected: Boolean
    get() = alamosInFront && mode == BarMode.CAPTURE

val BarState.records: Boolean
    get() = shownMode == BarMode.CAPTURE && !paused

val BarState.showsKeyboardPill: Boolean
    get() = task == null

val BarTask.progress: Float
    get() = if (total <= 0) 0f else (done.toFloat() / total).coerceIn(0f, 1f)

val BarTask.step: Int
    get() = if (total <= 0) 0 else done.coerceIn(0, total - 1) + 1
