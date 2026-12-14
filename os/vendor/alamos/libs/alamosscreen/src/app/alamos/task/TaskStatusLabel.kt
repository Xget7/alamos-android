package app.alamos.task

val TaskStatus.label: Int
    get() = when (this) {
        TaskStatus.PROPOSED -> R.string.task_proposed
        TaskStatus.RUNNING -> R.string.task_running
        TaskStatus.DONE -> R.string.task_done
        TaskStatus.INCOMPLETE -> R.string.task_incomplete
        TaskStatus.STOPPED -> R.string.task_stopped
        TaskStatus.INTERRUPTED -> R.string.task_interrupted
    }
