package app.alamos.bar.link

import android.content.ComponentName
import android.content.Intent
import app.alamos.bar.BarMode
import app.alamos.bar.BarTask

object BarLink {
    const val PACKAGE = "app.alamos.agent"
    const val SERVICE = "app.alamos.agent.BarLinkService"
    const val PERMISSION = "app.alamos.agent.permission.SYSTEM_BAR"

    fun intent(): Intent = Intent().setComponent(ComponentName(PACKAGE, SERVICE))
}

fun barSnapshot(turn: Long, mode: BarMode, task: BarTask?, paused: Boolean, front: Boolean): BarSnapshot = BarSnapshot().apply {
    this.turn = turn
    this.mode = BarWire.code(mode)
    taskStatus = BarWire.status(task)
    taskDone = task?.done ?: 0
    taskTotal = task?.total ?: 0
    taskLabel = task?.label
    this.paused = paused
    this.front = front
}
