package app.alamos.ui

import app.alamos.ui.tokens.AssistantColors
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction
import android.widget.LinearLayout
import app.alamos.ui.tokens.Motion
import app.alamos.ui.tokens.Size
import app.alamos.ui.tokens.Space
import app.alamos.ui.tokens.TextRole

enum class StepState { PLANNED, RUNNING, DONE, INCOMPLETE, STOPPED }

class StepRow(context: Context) : LinearLayout(context) {
    private val mark = StepMark(context, AssistantColors.RECEIPT)
    private val label = AlamosText(context, TextRole.ACTIVITY, AssistantColors.RECEIPT)
    private val count = AlamosText(context, TextRole.ACTIVITY, AssistantColors.RECEIPT)
    private val chevron = Chevron(context, AssistantColors.RECEIPT)
    private val rotate = SpringValue(Motion.small, 0f) { chevron.rotation = it }
    private val icon = context.dp(Size.ICON_SMALL)
    private val firstLine = (context.sp(TextRole.ACTIVITY.line) - icon) / 2
    private val wrapInset = (context.dp(Size.ROUND_SMALL) - context.sp(TextRole.ACTIVITY.line)) / 2
    private var shown: CharSequence = ""
    private var shownCount: CharSequence = ""
    private var shownWraps = false
    private var shownState = StepState.STOPPED
    private var changing = false
    private var opened: Boolean? = null

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        minimumHeight = context.dp(Size.ROUND_SMALL)

        label.maxLines = 1
        label.ellipsize = TextUtils.TruncateAt.END
        label.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO

        count.maxLines = 1
        count.fontFeatureSettings = TABULAR_FIGURES
        count.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        count.visibility = GONE

        addView(mark, LayoutParams(icon, icon))
        addView(label, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = context.dp(Space.S8) })
        addView(count, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginStart = context.dp(Space.S8) })
        addView(chevron, LayoutParams(icon, icon).apply { marginStart = context.dp(Space.S8) })
        chevron.visibility = GONE
    }

    fun showOpened(opened: Boolean?) {
        if (this.opened == opened) return
        val first = this.opened == null
        this.opened = opened
        isClickable = opened != null
        isFocusable = opened != null
        chevron.visibility = if (opened == null) GONE else VISIBLE
        val turn = if (opened == true) HALF_TURN else 0f
        if (first || !isShown) rotate.snap(turn) else rotate.to(turn)
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        val opened = opened ?: return
        info.addAction(if (opened) AccessibilityAction.ACTION_COLLAPSE else AccessibilityAction.ACTION_EXPAND)
    }

    override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean {
        val toggles = action == AccessibilityNodeInfo.ACTION_EXPAND || action == AccessibilityNodeInfo.ACTION_COLLAPSE
        return if (toggles && opened != null) performClick() else super.performAccessibilityAction(action, arguments)
    }

    fun show(
        state: StepState,
        text: CharSequence,
        stateLabel: CharSequence? = null,
        count: CharSequence? = null,
        wraps: Boolean = false,
    ) {
        val counted = count ?: ""
        shownState = state
        contentDescription = if (counted.isEmpty()) text else "$text, $counted"
        stateDescription = stateLabel
        val same = text.toString() == shown.toString() && counted.toString() == shownCount.toString()
        if (same && wraps == shownWraps) {
            if (!changing) writeState()
            return
        }
        shown = text
        shownCount = counted
        shownWraps = wraps
        if (label.text.isEmpty() || !motionEnabled() || !isShown) {
            for (part in listOf(label, this.count)) {
                part.animate().setUpdateListener(null).cancel()
                part.alpha = 1f
            }
            write()
            return
        }
        changing = true
        this.count.animate().alpha(0f).spring(Motion.fade)
        label.animate().alpha(0f).spring(Motion.fade).setUpdateListener {
            if (label.alpha > Motion.FADED) return@setUpdateListener
            label.animate().setUpdateListener(null)
            write()
            for (part in listOf(label, this.count)) part.animate().alpha(1f).spring(Motion.fade)
        }
    }

    /** The mark and the text change together, so a mark never stands next to the text of another state. */
    private fun write() {
        changing = false
        writeState()
        label.text = shown
        label.maxLines = if (shownWraps) Int.MAX_VALUE else 1
        label.ellipsize = if (shownWraps) null else TextUtils.TruncateAt.END
        count.text = shownCount
        count.visibility = if (shownCount.isEmpty()) GONE else VISIBLE
        gravity = if (shownWraps) Gravity.TOP else Gravity.CENTER_VERTICAL
        val edge = if (shownWraps) firstLine else 0
        for (part in listOf(mark, chevron)) (part.layoutParams as LayoutParams).topMargin = edge
        val inset = if (shownWraps) wrapInset else 0
        setPadding(0, inset, 0, inset)
        requestLayout()
    }

    private fun writeState() {
        mark.state = shownState
        label.setTextColor(if (shownState == StepState.RUNNING) AssistantColors.INK else AssistantColors.RECEIPT)
    }

    override fun onSetAlpha(alpha: Int): Boolean {
        mark.faded = alpha == 0
        return super.onSetAlpha(alpha)
    }

    private companion object {
        const val HALF_TURN = 180f
        const val TABULAR_FIGURES = "tnum"
    }
}

private class StepMark(context: Context, on: Int) : View(context) {
    var on = on
        set(value) {
            field = value
            invalidate()
        }

    var faded = false
        set(value) {
            if (field == value) return
            field = value
            updateMotion()
        }

    var state = StepState.STOPPED
        set(value) {
            if (field == value) return
            field = value
            invalidate()
            updateMotion()
        }

    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = context.dp(Size.STROKE.toFloat())
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val solid = Paint(Paint.ANTI_ALIAS_FLAG)
    private val check = Path()

    private val light = StepLight()
    private val motion = FrameLoop(this, needsMotion = true) { _, _ -> invalidate() }.apply {
        onRunning = { invalidate() }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        check.rewind()
        check.moveTo(w * 0.2f, h * 0.52f)
        check.lineTo(w * 0.42f, h * 0.74f)
        check.lineTo(w * 0.8f, h * 0.28f)
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        when (state) {
            StepState.RUNNING -> light.draw(canvas, width, height, motion.elapsedMs())
            StepState.DONE -> {
                stroke.color = on
                canvas.drawPath(check, stroke)
            }
            StepState.INCOMPLETE -> {
                stroke.color = on
                val arm = width * 0.23f
                canvas.drawLine(cx - arm, cy - arm, cx + arm, cy + arm, stroke)
                canvas.drawLine(cx - arm, cy + arm, cx + arm, cy - arm, stroke)
            }
            StepState.PLANNED -> {
                stroke.color = on
                canvas.drawCircle(cx, cy, width * 0.3f, stroke)
            }
            StepState.STOPPED -> {
                solid.color = on
                val half = width * 0.25f
                val corner = context.dp(Size.STROKE.toFloat())
                canvas.drawRoundRect(cx - half, cy - half, cx + half, cy + half, corner, corner, solid)
            }
        }
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        motion.visible(isVisible)
    }

    private fun updateMotion() {
        motion.wanted = state == StepState.RUNNING && !faded
    }
}

private class Chevron(context: Context, on: Int) : View(context) {
    var on = on
        set(value) {
            field = value
            invalidate()
        }

    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = context.dp(Size.STROKE.toFloat())
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val arrow = Path()

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        arrow.rewind()
        arrow.moveTo(w * 0.29f, h * 0.4f)
        arrow.lineTo(w * 0.5f, h * 0.6f)
        arrow.lineTo(w * 0.71f, h * 0.4f)
    }

    override fun onDraw(canvas: Canvas) {
        stroke.color = on
        canvas.drawPath(arrow, stroke)
    }
}
