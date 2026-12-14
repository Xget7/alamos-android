package app.alamos.bar

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import app.alamos.ui.AlamosIcon
import app.alamos.ui.AlamosIconView
import app.alamos.ui.AlamosText
import app.alamos.ui.AlamosType
import app.alamos.ui.GlassSource
import app.alamos.ui.GlassSurface
import app.alamos.ui.PressScale
import app.alamos.ui.SpringValue
import app.alamos.ui.dp
import app.alamos.ui.tokens.GlassStyle
import app.alamos.ui.tokens.Motion
import app.alamos.ui.tokens.Radius
import app.alamos.ui.tokens.Size
import app.alamos.ui.tokens.Space
import app.alamos.ui.tokens.TextRole
import kotlin.math.max

internal class TaskPill(context: Context, private val glass: GlassSource?) : FrameLayout(context) {
    val surface = GlassSurface(context)
    private val ring = ProgressRing(context)
    private val icon = AlamosIconView(context, Size.ICON_SMALL)
    private val text = AlamosText(context, TextRole.LABEL, BarThemes.INK, tabular = true)
    private val row = LinearLayout(context)
    private val press = PressScale.liquid(this)
    private var pressedShown = false

    init {
        isClickable = true
        isFocusable = true
        contentDescription = context.getString(R.string.bar_task_open)
        text.typeface = AlamosType.face(context, TEXT_WEIGHT)
        text.maxLines = 1
        text.ellipsize = TextUtils.TruncateAt.END
        row.gravity = Gravity.CENTER_VERTICAL
        val large = context.dp(Size.ICON_LARGE)
        row.addView(ring, LinearLayout.LayoutParams(large, large))
        row.addView(icon)
        row.addView(
            text,
            LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                marginStart = context.dp(Space.S8)
            },
        )
        surface.cornerDp = Radius.FULL
        surface.source = glass
        surface.addView(row, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))
        clipChildren = false
        addView(surface, LayoutParams(LayoutParams.WRAP_CONTENT, context.dp(Size.BAR_ROW), Gravity.CENTER))
    }

    fun tint(style: GlassStyle, blurs: Boolean) {
        surface.style = style
        surface.source = if (blurs) glass else null
        text.setTextColor(style.on)
        icon.tint(style.on)
        ring.tint(style.on)
    }

    fun show(task: BarTask, style: GlassStyle, blurs: Boolean = true) {
        tint(style, blurs)
        val runs = task.status == BarTaskStatus.RUNNING
        ring.visibility = if (runs) VISIBLE else GONE
        icon.visibility = if (runs) GONE else VISIBLE
        row.setPadding(context.dp(if (runs) Space.S8 else Space.S12), 0, context.dp(Space.S12), 0)
        val spoken: String
        when (task.status) {
            BarTaskStatus.RUNNING -> {
                ring.show(task.progress)
                text.text = context.getString(R.string.bar_task_step, task.step, task.total)
                spoken = context.getString(R.string.bar_task_step_spoken, task.step, task.total)
            }
            BarTaskStatus.DONE -> {
                icon.show(AlamosIcon.CHECK, style.on)
                spoken = task.label.ifEmpty { context.getString(R.string.bar_task_done) }
                text.text = spoken
            }
        }
        stateDescription = spoken
    }

    override fun getAccessibilityClassName(): CharSequence = Button::class.java.name

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val tall = max(context.dp(Size.TOUCH_TARGET), context.dp(Size.BAR_ROW))
        super.onMeasure(widthSpec, MeasureSpec.makeMeasureSpec(tall, MeasureSpec.EXACTLY))
    }

    private companion object {
        const val TEXT_WEIGHT = 800
    }

    override fun drawableStateChanged() {
        super.drawableStateChanged()
        if (isPressed == pressedShown) return
        pressedShown = isPressed
        press.show(isPressed)
        surface.glow(surface.width / 2f, surface.height / 2f, isPressed)
    }
}

private class ProgressRing(context: Context) : View(context) {
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = context.dp(RING_STROKE)
        strokeCap = Paint.Cap.ROUND
    }
    private var ink = BarThemes.INK
    private var shown = 0f
    private val change = SpringValue(Motion.medium, 0f) {
        shown = it
        invalidate()
    }

    fun tint(color: Int) {
        if (color == ink) return
        ink = color
        invalidate()
    }

    fun show(progress: Float) {
        if (progress == change.target) return
        if (isShown) change.to(progress) else change.snap(progress)
    }

    override fun onDraw(canvas: Canvas) {
        val radius = context.dp(RING_RADIUS)
        val cx = width / 2f
        val cy = height / 2f
        stroke.color = BarThemes.TRACK
        canvas.drawCircle(cx, cy, radius, stroke)
        stroke.color = ink
        if (shown > 0f) canvas.drawArc(cx - radius, cy - radius, cx + radius, cy + radius, -90f, 360f * shown, false, stroke)
    }

    private companion object {
        const val RING_RADIUS = 9f
        const val RING_STROKE = 3f
    }
}
