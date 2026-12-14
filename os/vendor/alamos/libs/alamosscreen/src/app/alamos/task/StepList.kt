package app.alamos.task

import app.alamos.ui.tokens.AssistantColors
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import android.widget.LinearLayout
import app.alamos.ui.AlamosText
import app.alamos.ui.cardBackground
import app.alamos.ui.dp
import app.alamos.ui.sp
import app.alamos.ui.tokens.Size
import app.alamos.ui.tokens.Space
import app.alamos.ui.tokens.TextRole

internal class StepList(context: Context) : LinearLayout(context) {
    private var steps: List<Step> = emptyList()
    private val dots = ArrayList<StepDot>()
    private val texts = ArrayList<AlamosText>()

    init {
        orientation = VERTICAL
        val pad = context.dp(Space.S16)
        setPadding(pad, pad, pad, pad)
        background = context.cardBackground(fill = AssistantColors.SURFACE)
    }

    fun show(state: TaskState) {
        if (state.steps != steps) build(state.steps)
        val status = state.status
        for (index in dots.indices) {
            val mark = if (state.screens.isEmpty()) markOf(index, state.reached, status)
                else state.observedSteps[index] ?: StepMark.WAITING
            dots[index].show(mark, status)
            texts[index].setTextColor(if (mark == StepMark.WAITING) AssistantColors.SECONDARY else AssistantColors.INK)
            texts[index].stateDescription = context.getString(
                when (mark) {
                    StepMark.DONE -> R.string.task_step_done
                    StepMark.FAILED -> R.string.task_step_failed
                    StepMark.ENDED -> R.string.task_step_ended
                    StepMark.CURRENT -> R.string.task_step_current
                    StepMark.WAITING -> R.string.task_step_waiting
                },
            )
        }
    }

    private fun build(steps: List<Step>) {
        this.steps = steps
        removeAllViews()
        dots.clear()
        texts.clear()
        var app: String? = null
        for (step in steps) {
            if (step.app != app) {
                val name = AlamosText(context, TextRole.CAPTION, AssistantColors.SECONDARY)
                name.text = step.app
                addView(name, params(if (app == null) 0 else Space.S16))
                app = step.app
            }
            val dot = StepDot(context)
            val text = AlamosText(context, TextRole.LABEL, AssistantColors.INK)
            text.text = step.text
            val row = LinearLayout(context)
            row.addView(dot, LayoutParams(context.dp(Size.ICON_SMALL), context.sp(TextRole.LABEL.line)))
            row.addView(text, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = context.dp(Space.S8) })
            addView(row, params(Space.S8))
            dots += dot
            texts += text
        }
    }

    private fun params(topDp: Int) =
        LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = context.dp(topDp) }
}

private class StepDot(context: Context) : View(context) {
    private var mark = StepMark.WAITING
    private var status = TaskStatus.RUNNING
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeWidth = context.dp(Size.STROKE.toFloat())
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val check = Path()

    fun show(mark: StepMark, status: TaskStatus) {
        if (mark == this.mark && status == this.status) return
        this.mark = mark
        this.status = status
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val top = (h - w) / 2f
        check.rewind()
        check.moveTo(w * 0.28f, top + w * 0.52f)
        check.lineTo(w * 0.44f, top + w * 0.68f)
        check.lineTo(w * 0.72f, top + w * 0.35f)
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val ring = width / 2f - paint.strokeWidth / 2
        when {
            mark == StepMark.DONE -> {
                line(AssistantColors.INK)
                canvas.drawPath(check, paint)
            }
            mark == StepMark.FAILED -> {
                line(AssistantColors.INK)
                val arm = width * 0.22f
                canvas.drawLine(cx - arm, cy - arm, cx + arm, cy + arm, paint)
                canvas.drawLine(cx - arm, cy + arm, cx + arm, cy - arm, paint)
            }
            mark == StepMark.WAITING -> {
                line(AssistantColors.SECONDARY)
                canvas.drawCircle(cx, cy, ring, paint)
            }
            mark == StepMark.CURRENT && status == TaskStatus.RUNNING -> {
                line(AssistantColors.INK)
                canvas.drawCircle(cx, cy, ring, paint)
                fill(AssistantColors.INK)
                canvas.drawCircle(cx, cy, width / 4f, paint)
            }
            mark == StepMark.ENDED || status == TaskStatus.STOPPED || status == TaskStatus.INTERRUPTED -> {
                fill(AssistantColors.SECONDARY)
                val half = width / 4f
                canvas.drawRoundRect(cx - half, cy - half, cx + half, cy + half, paint.strokeWidth, paint.strokeWidth, paint)
            }
            else -> {
                fill(AssistantColors.INK)
                canvas.drawCircle(cx, cy, width / 2f, paint)
            }
        }
    }

    private fun fill(color: Int) {
        paint.style = Paint.Style.FILL
        paint.color = color
    }

    private fun line(color: Int) {
        paint.style = Paint.Style.STROKE
        paint.color = color
    }
}
