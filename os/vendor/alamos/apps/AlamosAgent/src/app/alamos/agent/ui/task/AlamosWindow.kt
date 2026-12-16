package app.alamos.agent.ui.task

import app.alamos.task.ChatEntry
import app.alamos.task.TaskEntry
import app.alamos.task.TaskState
import app.alamos.task.TaskStatus
import app.alamos.task.open

internal interface TaskSurface {
    fun show(state: TaskState?)
    fun hide()
}

internal class AlamosWindow(private val surface: TaskSurface) {
    private var feed: RunFeed? = null
    private var watch: AutoCloseable? = null
    var known = false
        private set

    var state: TaskState? = null
        private set

    fun link(next: RunFeed?) {
        unlink()
        feed = next
        next?.dismissStopped()
        if (next == null) changed(null) else watch = next.observe(::changed)
    }

    fun unlink() {
        watch?.close()
        watch = null
        feed = null
        // The state before this moment is old when the window links again, so its change hides nothing.
        known = false
    }

    fun action(id: String) {
        feed?.action(id)
    }

    fun stop() {
        feed?.stop()
    }

    fun dismiss() {
        val shown = state ?: return
        if (shown.status == TaskStatus.PROPOSED) feed?.decline()
        else if (!shown.status.open && shown.showTaskCard) feed?.clear()
    }

    fun reopen() {
        val linked = feed ?: return
        if (linked.dismissStopped()) state = linked.state
    }

    /** The phone does a task of this chat, so the chat stays on the screen. */
    val working: Boolean get() = feed?.working == true

    fun chats(done: (List<ChatEntry>) -> Unit) = feed?.chats(done) ?: done(emptyList())

    fun tasks(done: (List<TaskEntry>) -> Unit) = feed?.tasks(done) ?: done(emptyList())

    fun open(chatId: String, done: (Boolean) -> Unit) = feed?.open(chatId, done) ?: done(false)

    fun openTask(entry: TaskEntry, done: (Boolean) -> Unit) = feed?.openTask(entry, done) ?: done(false)

    fun newChat(): Boolean = feed?.newChat() == true

    fun close() {
        feed?.close()
        surface.hide()
    }

    private fun changed(next: TaskState?) {
        val givesWay = known && next?.onMainScreen == true && state?.onMainScreen != true
        known = true
        state = next
        if (givesWay) surface.hide() else surface.show(next)
    }
}
