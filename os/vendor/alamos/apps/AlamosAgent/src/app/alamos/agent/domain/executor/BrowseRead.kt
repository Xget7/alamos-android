package app.alamos.agent.domain.executor

import app.alamos.agent.domain.command.PackageName
import app.alamos.agent.domain.command.Role
import app.alamos.agent.domain.command.Screen
import app.alamos.agent.domain.command.ScrollDirection
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean

internal class BrowseRead(
    private val screen: HiddenScreen,
    private val app: PackageName,
    private val compare: Boolean,
    private val timers: Deadlines,
    private val serial: Executor,
    private val done: (String?) -> Unit,
) : Deadline {
    private val closed = AtomicBoolean()
    private val labels = linkedSetOf<String>()
    private var pages = 0
    private var deadline: Deadline? = null
    private var pending: Deadline? = null
    private var watch: Watch? = null
    private var generation = 0
    private var size = 0

    fun start(): Deadline {
        post {
            deadline = timers.forScreenRecovery { post { finish("time limit") } }
            read(false)
        }
        return this
    }

    private fun post(action: () -> Unit) = serial.execute {
        if (!closed.get()) try { action() } catch (_: RuntimeException) { finish("unavailable") }
    }

    private fun read(retry: Boolean) {
        screen.read(app) { page -> post { collect(page, retry) } }
    }

    private fun collect(page: Screen?, retry: Boolean) {
        if (page?.app != app) return finish("screen changed")
        val before = labels.size
        for (node in page.elements) {
            if (node.password || node.role == Role.EDIT) continue
            val label = node.fullLabel?.take(320) ?: continue
            if (label in labels) continue
            if (size + label.length + 1 > 2850) return finish("text limit")
            labels.add(label)
            size += label.length + 1
        }
        if (labels.size == before) {
            if (!retry) pending = timers.recoverRead(2) { post { read(true) } } ?: return finish("no change")
            else finish("no change")
            return
        }
        pages++
        if (!compare || pages >= 8) return finish(if (compare) "page limit" else "detail")
        val id = ++generation
        var moved = false
        var changed = false
        fun schedule(attempt: Int) {
            if (id != generation) return
            pending?.cancel()
            fun next() {
                if (generation != id) return
                generation++
                watch?.close()
                watch = null
                read(false)
            }
            pending = timers.recoverRead(attempt) { post { next() } } ?: return next()
        }
        watch = screen.watch { post {
            if (!changed && generation == id) {
                changed = true
                if (moved) schedule(1)
            }
        } }
        screen.scroll(app, ScrollDirection.FORWARD) { result -> post {
            if (result != ActionResult.DONE) finish("scroll ended")
            else {
                moved = true
                schedule(if (changed) 1 else 2)
            }
        } }
    }

    private fun finish(reason: String) {
        if (!closed.compareAndSet(false, true)) return
        release()
        done(if (labels.isEmpty()) null else "Observed $pages view(s), $reason. Partial results.\n" + labels.joinToString("\n"))
    }

    override fun cancel() {
        if (closed.compareAndSet(false, true)) serial.execute { release() }
    }

    private fun release() {
        deadline?.cancel()
        pending?.cancel()
        runCatching { watch?.close() }
    }
}
