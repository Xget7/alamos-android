package app.alamos.ui

import android.view.Choreographer
import android.view.View

class FrameLoop(
    view: View,
    private val needsMotion: Boolean,
    private val tick: (frameNanos: Long, gapNanos: Long) -> Unit,
) {
    var wanted = false
        set(value) {
            field = value
            update()
        }

    var onRunning: (Boolean) -> Unit = {}

    var running = false
        private set

    private var attached = view.isAttachedToWindow
    private var visible = false
    private var startNanos = NOT_STARTED
    private var lastNanos = NOT_STARTED
    private val frames = Choreographer.FrameCallback(::frame)

    init {
        view.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(view: View) {
                attached = true
                update()
            }

            override fun onViewDetachedFromWindow(view: View) {
                attached = false
                update()
            }
        })
    }

    fun visible(isVisible: Boolean) {
        visible = isVisible
        update()
    }

    fun elapsedMs(): Float {
        if (startNanos == NOT_STARTED) return 0f
        return (lastNanos - startNanos) / NANOS_PER_MS / timeScale()
    }

    private fun update() {
        val now = wanted && attached && visible && (!needsMotion || motionEnabled())
        if (now == running) return
        running = now
        startNanos = NOT_STARTED
        lastNanos = NOT_STARTED
        val frameSource = Choreographer.getInstance()
        if (now) frameSource.postFrameCallback(frames) else frameSource.removeFrameCallback(frames)
        onRunning(now)
    }

    private fun frame(nanos: Long) {
        if (!running) return
        if (needsMotion && !motionEnabled()) return update()
        val gap = if (lastNanos == NOT_STARTED) 0L else nanos - lastNanos
        if (startNanos == NOT_STARTED) startNanos = nanos
        lastNanos = nanos
        tick(nanos, gap)
        Choreographer.getInstance().postFrameCallback(frames)
    }

    private companion object {
        const val NOT_STARTED = -1L
        const val NANOS_PER_MS = 1e6f
    }
}
