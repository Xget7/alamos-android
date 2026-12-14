package app.alamos.bar.host

import android.content.Context
import android.graphics.Region
import android.graphics.drawable.GradientDrawable
import android.view.MotionEvent
import android.view.ViewConfiguration
import kotlin.math.abs
import app.alamos.bar.BarThemes
import app.alamos.ui.spring
import app.alamos.ui.tokens.Motion
import app.alamos.ui.motionEnabled
import android.view.Gravity
import android.widget.FrameLayout
import app.alamos.ui.HomeShelf
import app.alamos.ui.dp
import app.alamos.ui.tokens.Palette
import app.alamos.ui.tokens.Size
import android.os.SystemClock
import android.view.View
import app.alamos.bar.BarMode
import app.alamos.bar.BarState
import app.alamos.bar.BarTask
import app.alamos.bar.SystemBar
import app.alamos.bar.link.BarAction
import app.alamos.bar.link.BarLinkClient
import app.alamos.ui.platform.WindowBlur

class SystemBarHost(context: Context) {
    private val bar = SystemBar(context, WindowBlur(context))
    private var home = false
    private var expanded = false
    private val recents = RecentApps(context) { apps, atHome ->
        home = atHome
        if (!home) expanded = false
        bar.showApps(apps)
        place()
    }
    private val link = BarLinkClient(context, ::onShow)
    private val place = IntArray(2)
    private var turn = 0L
    private var reportedTurn = 0L
    private var mode = BarMode.IDLE
    private var task: BarTask? = null
    private var light = false
    private var typing = false
    private var paused = false
    private var covered = false
    private var front = false

    private val root = FrameLayout(context)
    private val handle = FrameLayout(context)
    private val reveal = app.alamos.ui.AlamosIconButton(context, 24)
    private val line = GradientDrawable().apply { cornerRadius = context.dp(2f) }
    val view: View get() = root

    init {
        tintReveal()
        reveal.setOnClickListener {
            if (home && !covered && !front && !typing && mode == BarMode.IDLE) {
                expanded = true
                place()
                if (motionEnabled()) {
                    bar.translationY = context.dp(10f)
                    bar.alpha = 0f
                    bar.animate().translationY(0f).alpha(1f).spring(Motion.fade).start()
                }
            }
        }
        val slop = ViewConfiguration.get(context).scaledTouchSlop
        var x = 0f
        var y = 0f
        var tracking = false
        reveal.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    view.parent.requestDisallowInterceptTouchEvent(true)
                    x = event.rawX
                    y = event.rawY
                    tracking = true
                    view.isPressed = true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = abs(event.rawX - x)
                    val up = y - event.rawY
                    if (dx > slop && dx >= abs(up) || up < -slop) tracking = false
                    if (tracking && up > slop && up > dx) {
                        tracking = false
                        view.performClick()
                    }
                    view.isPressed = tracking
                }
                MotionEvent.ACTION_UP -> {
                    val dy = y - event.rawY
                    val dx = abs(event.rawX - x)
                    if (tracking && (dy > slop && dy > dx || abs(dy) <= slop && dx <= slop)) view.performClick()
                    tracking = false
                    view.isPressed = false
                }
                MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> {
                    tracking = false
                    view.isPressed = false
                }
            }
            true
        }
        bar.onCollapse = { expanded = false; place() }
        bar.onApp = recents::open
        bar.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> bar.post(::publishShelf) }
        root.addView(bar, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        val mark = View(context).apply { background = line }
        handle.addView(mark, FrameLayout.LayoutParams(context.dp(40), context.dp(4), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
            bottomMargin = context.dp(7)
        })
        root.addView(handle, FrameLayout.LayoutParams(context.dp(88), context.dp(Size.TOUCH_TARGET), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
        root.addView(reveal, FrameLayout.LayoutParams(context.dp(48), context.dp(48), Gravity.BOTTOM or Gravity.START).apply {
            marginStart = context.dp(20)
            bottomMargin = context.dp(12)
        })
        handle.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        line.setColor(Palette.INK)
        place()
        bar.level = link::level
        bar.onTalk = { link.act(BarAction.TALK, turn) }
        bar.onType = { link.act(BarAction.TYPE, turn) }
        bar.onTask = { link.act(BarAction.TASK, turn) }
        bar.onStop = { link.act(BarAction.STOP, turn) }
        bar.onDiscard = { link.act(BarAction.DISCARD, turn) }
        bar.onPause = { link.act(if (paused) BarAction.RESUME else BarAction.PAUSE, turn) }
    }

    fun start() {
        link.start()
        recents.start()
    }

    fun stop() {
        HomeShelf.show(null)
        recents.stop()
        link.stop()
    }

    private fun tintReveal() = reveal.show(app.alamos.ui.AlamosIcon.CHEVRON_UP,
        if (light) BarThemes.onLight else BarThemes.onDark, root.context.getString(app.alamos.bar.R.string.bar_expand))

    fun darkIntensity(value: Float) {
        light = value > LIGHT_FROM
        tintReveal()
        line.setColor(if (light) Palette.INK else Palette.WHITE)
        render()
    }

    fun typing(value: Boolean) {
        typing = value
        place()
        render()
    }

    fun hidden(value: Boolean) {
        covered = value
        place()
    }

    fun addTouchable(region: Region) {
        val control = when {
            bar.isShown -> bar
            reveal.isShown -> reveal
            else -> return
        }
        control.getLocationInWindow(place)
        region.op(place[0], place[1], place[0] + control.width, place[1] + control.height, Region.Op.UNION)
    }

    private fun onShow(turn: Long, mode: BarMode, task: BarTask?, paused: Boolean, front: Boolean) {
        this.front = front
        this.turn = turn
        this.mode = mode
        this.task = task
        this.paused = paused
        place()
        render()
        if (mode == BarMode.CAPTURE && turn != reportedTurn) reportFirstFrame(turn)
    }

    private fun reportFirstFrame(turn: Long) {
        reportedTurn = turn
        if (!bar.isAttachedToWindow) return
        bar.viewTreeObserver.registerFrameCommitCallback { link.drawn(turn, SystemClock.elapsedRealtimeNanos()) }
        bar.invalidate()
    }

    private fun place() {
        val hidden = covered || front
        root.visibility = if (hidden) View.INVISIBLE else View.VISIBLE
        if (hidden || typing || mode != BarMode.IDLE) expanded = false
        val showControls = mode != BarMode.IDLE || (home && expanded && !typing)
        reveal.visibility = if (home && !typing && !showControls) View.VISIBLE else View.GONE
        if (!showControls || hidden) {
            bar.animate().cancel()
            bar.alpha = 1f
            bar.translationY = 0f
        }
        bar.visibility = if (showControls) View.VISIBLE else View.GONE
        handle.visibility = if (showControls) View.GONE else View.VISIBLE
        if (home && expanded && showControls) bar.post(::publishShelf) else HomeShelf.show(null)
    }

    private fun publishShelf() {
        if (!home || !expanded || !bar.isShown || !bar.isLaidOut) {
            HomeShelf.show(null)
            return
        }
        bar.getLocationOnScreen(place)
        HomeShelf.show(place[1])
    }

    private fun render() = bar.show(BarState(mode, light, task, typing, paused = paused))

    private companion object {
        const val LIGHT_FROM = 0.5f
    }
}
