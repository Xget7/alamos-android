package app.alamos.task

import app.alamos.ui.tokens.AssistantColors
import android.content.Context
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import app.alamos.ui.AlamosIcon
import app.alamos.ui.AlamosIconButton
import app.alamos.ui.FrameLoop
import app.alamos.ui.dp
import app.alamos.ui.motionEnabled
import app.alamos.ui.tokens.Size
import app.alamos.ui.tokens.Space

internal class HearRow(context: Context, ink: Int) : LinearLayout(context) {
    var onDiscard: () -> Unit = {}
    var onReview: () -> Unit = {}
    var onSend: () -> Unit = {}
    var level: () -> Float = { 0f }

    var reviews = true
        set(value) {
            if (field == value) return
            field = value
            stop.visibility = if (value) VISIBLE else GONE
        }

    private val cancel = AlamosIconButton(context, Size.ROUND_SMALL)
    private val trail = VoiceTrail(context, ink)
    private val stop = AlamosIconButton(context, Size.ROUND_SMALL)
    private val send = AlamosIconButton(context, Size.ROUND)
    private val buttons = listOf(cancel, stop, send)
    private val parts = listOf<View>(cancel, trail, stop, send)
    private val move = context.dp(HearRowMotion.MOVE_DP)

    private var hears = false
    private val recording = FrameLoop(this, needsMotion = false, ::frame)

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        clipChildren = false
        clipToPadding = false
        setPadding(context.dp(Space.S4), 0, context.dp(Space.S4), 0)
        addView(cancel)
        addView(
            trail,
            LayoutParams(0, LayoutParams.MATCH_PARENT, 1f).apply {
                marginStart = context.dp(Space.S4)
                marginEnd = context.dp(Space.S4)
            },
        )
        addView(stop)
        addView(send)
        cancel.show(AlamosIcon.CLOSE, AssistantColors.answer, context.getString(R.string.task_discard))
        stop.show(AlamosIcon.STOP, AssistantColors.answer, context.getString(R.string.task_review))
        send.show(AlamosIcon.SEND, AssistantColors.primary, context.getString(R.string.task_send_voice))
        trail.contentDescription = context.getString(R.string.task_recording)
        cancel.setOnClickListener { once(onDiscard) }
        stop.setOnClickListener { once(onReview) }
        send.setOnClickListener { once(onSend) }
        hear(false)
    }

    fun hear(on: Boolean) {
        hears = on
        for (button in buttons) button.isEnabled = on
        if (on) trail.rest()
        recording.wanted = on
    }

    fun place(atMs: Float) {
        visibility = if (atMs > 0f) VISIBLE else INVISIBLE
        parts.forEachIndexed { index, part ->
            val shown = HearRowMotion.part(atMs, index)
            part.alpha = shown
            part.translationX = move * (1f - shown)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean = hears

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        recording.visible(isVisible)
    }

    private fun once(act: () -> Unit) {
        if (!hears) return
        hears = false
        for (button in buttons) button.isEnabled = false
        act()
    }

    private fun frame(nanos: Long, gapNanos: Long) {
        trail.advance(level(), gapNanos / NANOS, motionEnabled())
    }

    private companion object {
        const val NANOS = 1e9f
    }
}
